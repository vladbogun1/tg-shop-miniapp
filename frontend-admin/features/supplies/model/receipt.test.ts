import { describe, expect, it } from "vitest";
import { countLines, countTarget, matches } from "./count";
import type { PendingEdit } from "./edit-queue";
import { agreedPrice, asideReason, priceButtons, priceNotes, receiptOf, refreshIn, typedPrice } from "./receipt";
import type { SupplyPriceDecision, SupplyReceiptPrice, SupplyReceiptRow, SupplySheetRow } from "./types";

const price = (change: Partial<SupplyReceiptPrice> = {}): SupplyReceiptPrice => ({
  seen: "s",
  priceMinor: 190_000,
  compareAtMinor: null,
  suggestedMinor: 222_000,
  unitMinor: 111_042,
  fresh: false,
  holders: 0,
  decision: null,
  ...change,
});
const decided = (priceMinor: number, at: string): SupplyPriceDecision => ({ priceMinor, way: "MANUAL", by: null, at });
const row = (goods: string, change: Partial<SupplyReceiptRow> = {}): SupplyReceiptRow => ({
  goods,
  title: "Мышь",
  variant: null,
  picture: null,
  shown: true,
  state: "READY",
  counted: 1,
  accepted: 1,
  damaged: 0,
  putAside: 0,
  waiting: 0,
  stockBefore: 0,
  stockAfter: 1,
  heldPeople: 0,
  heldQty: 0,
  notified: 0,
  free: 1,
  price: price(),
  ...change,
});
const labels = (r: SupplyReceiptRow, rows = [r]) => priceButtons(r, rows).map((b) => `${b.way} ${b.label} ${b.minor}`);

describe("кнопки цены", () => {
  it("разные цены — обе, совпали — одна", () => {
    expect(labels(row("a"))).toEqual(["KEEP Оставить 190000", "SUGGESTED По расчёту 222000"]);
    expect(labels(row("a", { price: price({ suggestedMinor: 190_000 }) }))).toEqual(["KEEP Оставить 190000"]);
  });

  it("у новой карточки без цены — только расчётная, с ценой человека — и его", () => {
    expect(labels(row("a", { price: price({ fresh: true, priceMinor: 0 }) }))).toEqual(["SUGGESTED По расчёту 222000"]);
    expect(labels(row("a", { price: price({ fresh: true, priceMinor: 250_000 }) }))).toEqual(["KEEP Ваша цена 250000", "SUGGESTED По расчёту 222000"]);
    expect(labels(row("a", { price: price({ fresh: true, priceMinor: 222_000 }) }))).toEqual(["KEEP По расчёту 222000"]);
  });

  it("без «Финансов» расчётной нет, а у новой карточки остаётся только «Своя»", () => {
    expect(labels(row("a", { price: price({ suggestedMinor: null, unitMinor: null }) }))).toEqual(["KEEP Оставить 190000"]);
    expect(labels(row("a", { price: price({ fresh: true, priceMinor: 0, suggestedMinor: null }) }))).toEqual([]);
  });

  it("подтвердили другой вариант — предлагаем общую цену", () => {
    const red = row("a/red", { price: price({ decision: decided(230_000, "2026-12-29T10:00:00Z") }) });
    const blue = row("a/blue");
    expect(labels(blue, [red, blue])).toEqual(["MANUAL Общая цена 230000"]);
    expect(labels(row("b"), [red, row("b")])).toHaveLength(2);
  });
});

describe("цена вариантов одной карточки", () => {
  const first = row("a/red", { price: price({ decision: decided(230_000, "2026-12-29T10:00:00Z") }) });
  const later = row("a/blue", { price: price({ decision: decided(240_000, "2026-12-29T10:01:00Z") }) });

  it("верно последнее решение, прежнее нужно подтвердить заново", () => {
    expect(agreedPrice(first, [first, later])).toBeNull();
    expect(agreedPrice(later, [first, later])).toBe(240_000);
    expect(receiptOf([first, later]).open).toEqual([first]);
  });
});

describe("пояснения к цене", () => {
  const notes = (p: SupplyReceiptPrice, minor: number) => priceNotes(row("a", { price: p }), minor, String).map((n) => n.text);
  it("говорят, чем цена опасна и была ли другой", () => {
    expect(notes(price(), 190_000)).toEqual(["Цена остаётся"]);
    expect(notes(price({ holders: 1, compareAtMinor: 200_000 }), 222_000)).toEqual(["Скидка закончится", "Покупатель с бронью заплатит новую цену", "Было 190000"]);
    expect(notes(price({ fresh: true }), 100_000)).toEqual(["Ниже закупки", "Цена новой карточки"]);
  });
});

describe("расчёт прихода", () => {
  it("спорные выше, ждём и то, чего не было, и остаток", () => {
    const aside = row("?x", { accepted: 0, putAside: 1, price: null });
    const missing = row("c", { counted: 0, accepted: 0, waiting: 2, price: null });
    const r = receiptOf([row("a", { waiting: 1 }), aside, missing]);
    expect(r.rows.map((x) => x.goods)).toEqual(["?x", "a"]);
    expect(r.waiting.map((x) => x.goods)).toEqual(["a", "c"]);
    expect(r).toMatchObject({ counted: 2, heldPeople: 0 });
    expect(asideReason(aside)).toBe("Нет в магазине");
    expect(asideReason(row("a", { state: "DISPUTED" }))).toBe("Пересчёты не совпали");
  });

  it("цена руками", () => {
    expect(["2 220", "1999,5", "0", "", "12a", "9999999"].map(typedPrice)).toEqual([222_000, 199_950, null, null, null, null]);
  });

  it("перечитывается за минуту до срока, но не чаще раза в 10 секунд", () => {
    const now = Date.parse("2026-12-29T10:00:00Z");
    expect(refreshIn("2026-12-29T10:05:00Z", now)).toBe(240_000);
    expect(refreshIn("2026-12-29T10:00:30Z", now)).toBe(10_000);
    expect(refreshIn(null, now)).toBe(false);
  });
});

describe("строки пересчёта", () => {
  const sheet: SupplySheetRow = { goods: "a", title: "Мышь X2", variant: "белая", picture: null, words: ["幽灵白"], counted: null, again: null, damaged: 0, marks: [], said: "" };
  const waiting = (goods: string, after: string) => ({ field: "COUNT", target: countTarget("7", goods), before: "", after }) as PendingEdit;

  it("к ведомости добавляется найденное и то, что ждёт связи, — без повторов", () => {
    const lines = countLines([sheet], [{ goods: "b", title: "Коврик", variant: null, picture: null }, { goods: "a", title: "Мышь", variant: null, picture: null }], [waiting("b", "1;;0;;"), waiting("?z", "2;;0;;Кабель")], "7");
    expect(lines.map((l) => [l.goods, l.title, l.added])).toEqual([["a", "Мышь X2", false], ["b", "Коврик", true], ["?z", "Кабель", true]]);
    expect(countLines([], [], [waiting("b", "1;;0;;")], "8")).toEqual([]);
  });

  it("ищется и по словам поставщика", () => {
    const [line] = countLines([sheet], [], [], "7");
    expect([matches(line, "x2 бел"), matches(line, "幽灵"), matches(line, ""), matches(line, "черная")]).toEqual([true, true, true, false]);
  });
});
