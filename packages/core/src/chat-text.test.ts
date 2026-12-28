import { describe, expect, it } from "vitest";
import { chatBlocks, findOrderByShort, isValidCard, isValidIban, parseChatText, type ChatToken } from "./chat-text";

// Все номера выдуманные: контрольные суммы посчитаны здесь же, чтобы в репозитории не было настоящих реквизитов.
function fakeIban(bban: string): string {
  for (let c = 2; c < 99; c++) {
    const iban = `UA${String(c).padStart(2, "0")}${bban}`;
    if (isValidIban(iban)) return iban;
  }
  throw new Error("no check digits");
}
const IBAN = fakeIban("000000" + "0000000001234567890");
const CARD = "4242424242424242"; // общеизвестная тестовая карта
const TTN = "59000000000001";
const TTN2 = "20400000000002";
const TAX = "1234567890";

const flat = (text: string) => parseChatText(text).flat();
const copies = (text: string) =>
  flat(text).flatMap((t) => (t.type === "copy" ? [[t.kind, t.value]] : []));
const rows = (text: string) =>
  chatBlocks(text).flatMap((b) => (b.type === "row" ? [[b.label, b.token.kind, b.token.value]] : []));
const raw = (lines: ChatToken[][]) => lines.map((l) => l.map((t) => t.raw).join("")).join("\n");

const TEMPLATE = [
  "Реквізити для оплати:",
  "",
  "Картка: 4242 4242 4242 4242",
  `IBAN: ${IBAN}`,
  "Отримувач: ФОП Тестенко Т.Т.",
  `ЄДРПОУ: ${TAX}`,
  "Призначення платежу: Оплата за товар",
].join("\n");

const BANK_PASTE = ["Отримувач", "Тестенко Тест", "", "IBAN", IBAN, "", "РНОКПП/ЄДРПОУ", "-", TAX, "", "Призначення платежу:", "сплата за товар"].join("\n");

describe("checksums", () => {
  it("accepts valid and rejects a changed digit", () => {
    expect(isValidIban(IBAN)).toBe(true);
    expect(isValidIban(IBAN.slice(0, -1) + "1")).toBe(false);
    expect(isValidCard(CARD)).toBe(true);
    expect(isValidCard("4242424242424241")).toBe(false);
    expect(isValidCard("0000000000000000")).toBe(false);
  });
});

describe("parseChatText: copyable values", () => {
  it("reads the shop's template", () => {
    expect(copies(TEMPLATE)).toEqual([
      ["card", CARD],
      ["iban", IBAN],
      ["recipient", "ФОП Тестенко Т.Т."],
      ["taxId", TAX],
      ["purpose", "Оплата за товар"],
    ]);
  });

  it("reads the russian template", () => {
    const text = `Карта: ${CARD}\nПолучатель: Тест Т.\nЕДРПОУ: 12345678\nНазначение платежа: Оплата за товар`;
    expect(copies(text).map(([k]) => k)).toEqual(["card", "recipient", "taxId", "purpose"]);
  });

  it("reads a paste from a bank app: label above the value", () => {
    expect(copies(BANK_PASTE)).toEqual([
      ["recipient", "Тестенко Тест"],
      ["iban", IBAN],
      ["taxId", TAX],
      ["purpose", "сплата за товар"],
    ]);
  });

  it("reads bare values", () => {
    expect(copies(IBAN)).toEqual([["iban", IBAN]]);
    expect(copies(IBAN.replace(/(.{4})/g, "$1 ").trim())).toEqual([["iban", IBAN]]);
    expect(copies(` ${TAX}\n`)).toEqual([["code", TAX]]);
    expect(copies(CARD)).toEqual([["card", CARD]]);
    expect(copies(TTN)).toEqual([["ttn", TTN]]);
  });

  it("finds a parcel number inside a sentence", () => {
    expect(copies(`Ваше замовлення відправлено!\nТТН ${TTN}`)).toEqual([["ttn", TTN]]);
    expect(copies(`Ваша ТТН 20 4000 0000 0002, гарного дня`)).toEqual([["ttn", TTN2]]);
  });

  it("finds phones in the usual spellings", () => {
    for (const p of ["0670000001", "+380670000001", "+38 (067) 000-00-01", "067 000 00 01", "380670000001", "+380 67 000 00 01", "+380 (67) 000-00-01"]) {
      expect(copies(`Номер ${p}`), p).toEqual([["phone", p.startsWith("+") ? "+380670000001" : p.replace(/\D/g, "")]]);
    }
  });

  it("finds a promo code, but not an ordinary word after «промокод»", () => {
    expect(copies("Ваш промокод: REVIEW-10AB діє до неділі")).toEqual([["promo", "REVIEW-10AB"]]);
    expect(copies("промокод знижка не працює")).toEqual([]);
    expect(copies("промокод test")).toEqual([]);
    expect(copies("промокод 1000 грн")).toEqual([]);
    expect(copies("промокод SPRING_10")).toEqual([["promo", "SPRING_10"]]);
  });

  it("leaves random digits alone", () => {
    for (const s of [
      "4242424242424241",
      `UA00${IBAN.slice(4)}`.replace(/.$/, "7"),
      "123456789012345678901234567890",
      `1${TTN}`,
      "Ціна 1499 грн, 2 шт",
      "2026-12-28 14:05",
      "2026-12-28 2026-12-30",
      "з 2026-12-28 до 2026-12-30",
      `у мене ${TAX} подій`,
    ])
      expect(copies(s), s).toEqual([]);
  });

  it("copies the whole purpose, even with an order number in it", () => {
    const purpose = "Оплата замовлення #1a2b3c4d";
    expect(copies(`Призначення платежу: ${purpose}`)).toEqual([["purpose", purpose]]);
    expect(copies(`Призначення платежу:\n${purpose}`)).toEqual([["purpose", purpose]]);
    expect(rows(`Призначення платежу: ${purpose}`)).toEqual([["Призначення платежу", "purpose", purpose]]);
  });

  it("does not take an ordinary sentence for a requisite", () => {
    expect(copies("Отримувач завтра забере посилку")).toEqual([]);
    expect(copies("Отримувач:")).toEqual([]);
    expect(copies("Отримувач:\nIBAN:")).toEqual([]);
  });
});

describe("parseChatText: links and orders", () => {
  const links = (text: string) => flat(text).flatMap((t) => (t.type === "link" ? [[t.url, t.product]] : []));

  it("opens http(s) only and drops the punctuation after it", () => {
    expect(links("Дивіться (https://vt.tiktok.com/ZS123/).")).toEqual([["https://vt.tiktok.com/ZS123/", null]]);
    expect(links("https://uk.wikipedia.org/wiki/A_(b), так")).toEqual([["https://uk.wikipedia.org/wiki/A_(b)", null]]);
    expect(links("javascript:alert(1) data:text/html,x")).toEqual([]);
  });

  it("knows the shop's product pages in every language", () => {
    expect(links("https://chisetup.com.ua/product/atk-x1")).toEqual([["https://chisetup.com.ua/product/atk-x1", "atk-x1"]]);
    expect(links("chisetup.com.ua/ru/product/atk-x1")).toEqual([["https://chisetup.com.ua/ru/product/atk-x1", "atk-x1"]]);
    expect(links("https://chisetup.com.ua.evil.com/product/atk-x1")[0][1]).toBeNull();
    expect(links("https://evil-chisetup.com.ua/product/atk-x1")[0][1]).toBeNull();
    expect(links("https://demo.chisetup.com.ua/product/atk-x1")[0][1]).toBeNull();
  });

  it("does not cut a link out of an e-mail or another host", () => {
    for (const s of ["info@chisetup.com.ua", "demo.chisetup.com.ua/product/x", "evil-chisetup.com.ua"]) expect(links(s), s).toEqual([]);
    expect(links("(chisetup.com.ua)")).toEqual([["https://chisetup.com.ua/", null]]);
  });

  it("does not look for numbers inside a link", () => {
    expect(copies(`https://novaposhta.ua/tracking/?cargo_number=${TTN}`)).toEqual([]);
  });

  it("finds order numbers", () => {
    const orders = (text: string) => flat(text).flatMap((t) => (t.type === "order" ? [t.short] : []));
    expect(orders("Замовлення #FD24b65f відправлено")).toEqual(["fd24b65f"]);
    expect(orders("замовлення - 12befabe")).toEqual(["12befabe"]);
    expect(orders("#fd24b65f0")).toEqual([]);
    expect(orders("слово deadbeef саме по собі")).toEqual([]);
  });

  it("points at one order only", () => {
    const list = [{ id: "FD24B65F-1" }, { id: "12befabe-1" }, { id: "12befabe-2" }];
    expect(findOrderByShort(list, "fd24b65f")).toBe(list[0]);
    expect(findOrderByShort(list, "12befabe")).toBeNull();
    expect(findOrderByShort(undefined, "12befabe")).toBeNull();
  });
});

describe("nothing is lost", () => {
  it.each([TEMPLATE, BANK_PASTE, "", "\n\n", ` ${TAX} `, "a\r\nb", `текст https://a.ua, ще #fd24b65f і ${TTN}!`])("%j", (text) => {
    expect(raw(parseChatText(text))).toBe(text);
  });
});

describe("chatBlocks", () => {
  it("turns requisites into labelled rows", () => {
    expect(rows(TEMPLATE)).toEqual([
      ["Картка", "card", CARD],
      ["IBAN", "iban", IBAN],
      ["Отримувач", "recipient", "ФОП Тестенко Т.Т."],
      ["ЄДРПОУ", "taxId", TAX],
      ["Призначення платежу", "purpose", "Оплата за товар"],
    ]);
    expect(chatBlocks(TEMPLATE)[0]).toEqual({ type: "text", tokens: [{ type: "text", raw: "Реквізити для оплати:" }] });
  });

  it("moves a label from the line above into the row", () => {
    expect(chatBlocks(BANK_PASTE).every((b) => b.type === "row")).toBe(true);
    expect(rows(BANK_PASTE).map((r) => r[0])).toEqual(["Отримувач", "IBAN", "РНОКПП/ЄДРПОУ", "Призначення платежу"]);
  });

  it("keeps a value inside a sentence inline", () => {
    const blocks = chatBlocks(`Ваша ТТН ${TTN}, гарного дня`);
    expect(blocks).toHaveLength(1);
    expect(blocks[0].type).toBe("text");
  });

  it("shows a product link as a card, with the sentence kept", () => {
    const url = "https://chisetup.com.ua/product/atk-x1";
    expect(chatBlocks(url).map((b) => b.type)).toEqual(["product"]);
    expect(chatBlocks(`Ось він: ${url}\nдякую`).map((b) => b.type)).toEqual(["text", "product", "text"]);
  });

  it("keeps blank lines inside plain text", () => {
    expect(chatBlocks("а\n\nб")).toEqual([
      { type: "text", tokens: ["а", "\n", "\n", "б"].map((r) => ({ type: "text", raw: r })) },
    ]);
  });
});
