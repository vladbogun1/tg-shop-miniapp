import { describe, expect, it } from "vitest";
import { ApiError } from "@shop/core/errors";
import { changeText, correctionWarnings, correctionWays, jump, likeTitle, paidFor, refusalOf, unitNow, withSold } from "./correction";
import type { Pair } from "./ledger";
import type { SupplyView } from "./types";

const view = (change: Partial<SupplyView> = {}) => ({ phase: "RECEIVED", finance: true, deleted: false, ...change }) as SupplyView;
const pair = (position: object = {}, order: object = {}) =>
  ({
    position: { id: "7", state: "ACTIVE", received: 3, qty: 3, card: { value: "g" }, price: { netMinor: 30_000, netUahMinor: 180_000 }, ...position },
    order: { id: "1", state: "FIXED", fields: { CURRENCY: "CNY" }, money: { currency: "CNY", rate: "6.5" }, ...order },
  }) as unknown as Pair;
const kinds = (v: SupplyView, p: Pair) => correctionWays(v, p).map((w) => w.kind);
const refused = (code: string, details: Record<string, unknown>) => new ApiError("Текст сервера", 409, code, undefined, details);

describe("что можно исправить", () => {
  it("с правом «Финансы» — всё, без него — только товар и количество", () => {
    expect(kinds(view(), pair())).toEqual(["GOODS", "PRICE", "QTY", "RATE", "SUPPLY"]);
    expect(kinds(view({ finance: false }), pair())).toEqual(["GOODS", "QTY"]);
  });
  it("пока товар не приехал — только деньги", () => {
    expect(kinds(view({ phase: "FIXED" }), pair({ received: 0 }))).toEqual(["PRICE", "RATE"]);
    expect(kinds(view({ phase: "FIXED", finance: false }), pair({ received: 0 }))).toEqual([]);
  });
  it("у старого незакрытого заказа, черновика, убранной строки и гривневого курса исправлять нечего", () => {
    expect(kinds(view({ phase: "FIXED" }), pair({ received: 0 }, { state: "LEGACY" }))).toEqual([]);
    expect(kinds(view({ phase: "REVIEW" }), pair())).toEqual([]);
    expect(kinds(view(), pair({ state: "SPLIT" }))).toEqual([]);
    expect(kinds(view(), pair({}, { money: { currency: "UAH", rate: null } }))).not.toContain("RATE");
  });
});

describe("закупка сейчас", () => {
  it("в той валюте, в которой её хранит поставка", () => {
    expect(unitNow(pair(), "UAH")).toBe(60_000);
    expect(unitNow(pair(), "CNY")).toBe(10_000);
    expect(unitNow(pair(), "USD")).toBeNull();
    expect(unitNow(pair({ price: null }), "UAH")).toBeNull();
  });
});

describe("сколько стоит строка", () => {
  const paid = (price: object, order: object = {}) => paidFor(pair({ price: { unitMinor: 10_000, discountMinor: 0, netMinor: 30_000, netUahMinor: 180_000, ...price } }, order));
  it("исправленная закупка называется исправленной, копейки округления — нет", () => {
    expect(paid({})?.corrected).toBe(false);
    expect(paid({ netMinor: 30_002 })?.corrected).toBe(false);
    expect(paid({ netMinor: 29_000, discountMinor: 1_000 })?.corrected).toBe(false);
    expect(paid({ netMinor: 33_000 })?.corrected).toBe(true);
    expect(paid({ netMinor: 33_000 }, { state: "REVIEW" })?.corrected).toBe(false);
  });
  it("после исправления в гривне показывает гривны", () => {
    expect(paid({ netMinor: null })?.text).toContain("₴");
    expect(paid({ netMinor: null, netUahMinor: null })).toBeNull();
    expect(paidFor(pair({ price: null }))).toBeNull();
  });
});

it("скачок закупки в разы настораживает, обычная правка — нет", () => {
  expect(jump("PRICE", { was: "31595", became: "710" }, "UAH")).toMatch(/меньше в 45 раз\. Сумма указана в ₴/);
  expect(jump("RATE", { was: "4.5", became: "45" }, null)).toMatch(/^Курс станет больше в 10 раз/);
  expect(jump("PRICE", { was: "60000", became: "70000" }, "UAH")).toBeNull();
  expect(jump("PRICE", { was: null, became: "70000" }, "UAH")).toBeNull();
  expect(jump("QTY", { was: "1", became: "9" }, null)).toBeNull();
});

describe("слова", () => {
  it("значение читается по виду исправления", () => {
    expect(changeText("QTY", "4", null)).toMatch(/^4\sшт\.$/);
    expect(changeText("RATE", "6.50", null)).toBe("6,50");
    expect(changeText("SUPPLY", "12", null)).toBe("№12");
    expect(changeText("PRICE", "11000", "CNY")).toContain("¥");
    expect(changeText("GOODS", null, null)).toBe("неизвестно");
  });
  it("незнакомое предупреждение не показывается кодом", () => {
    expect(correctionWarnings(["SHOWN", "NEW_CODE"])).toEqual(["Карточка появится на сайте"]);
  });
});

it("правильный товар ищем по модели, без цвета", () => {
  expect(likeTitle("Наушники MCHOSE V9 Pro чёрно-красные")).toBe("Наушники MCHOSE V9");
  expect(likeTitle("Мышь ATK Dragonfly A9 Plus 3.0 розовая")).toBe("Мышь ATK Dragonfly A9 Plus 3.0");
  expect(likeTitle("Кейкапы Красное солнце")).toBe("Кейкапы Красное");
  expect(likeTitle("Кейкапы 120")).toBe("Кейкапы");
  expect(likeTitle("Коврик")).toBe("Коврик");
});

describe("отказ склада", () => {
  it("количество: называет наименьшее возможное", () => {
    const r = refusalOf(refused("SALE_PROOF_REQUIRED", { left: 1 }), "QTY", 5, true);
    expect(r.possible).toBe(4);
    expect(r.text).toMatch(/Меньше 4\sшт\. поставить нельзя/);
  });
  it("товар: про проданное спрашивает только того, кто может ответить", () => {
    const e = refused("SALE_PROOF_REQUIRED", { left: 2, orders: ["a", "b"] });
    expect(refusalOf(e, "GOODS", 4, true)).toMatchObject({ possible: 2, orders: ["a", "b"] });
    expect(refusalOf(e, "GOODS", 4, false)).toMatchObject({ possible: 2, orders: [] });
  });
  it("товар: если на полке ничего нет, лишней кнопки не будет", () => {
    expect(refusalOf(refused("SALE_PROOF_REQUIRED", { left: 0, orders: ["a"] }), "GOODS", 1, false)).toMatchObject({ possible: null, orders: [] });
    expect(refusalOf(refused("HOLD_CONFLICT", { left: 0 }), "GOODS", 1, true).text).toBe("Все эти товары отложены для покупателей");
  });
  it("остальное — словами сервера", () => {
    expect(refusalOf(refused("PRODUCT_GONE", {}), "GOODS", 1, true).text).toBe("Текст сервера");
  });
});

it("ответы о проданном складываются, а новый заменяет прежний", () => {
  const first = withSold({ kind: "GOODS", lineId: "7" }, { a: true, b: false });
  expect(withSold(first, { b: true, c: false }).sales).toEqual([
    { orderId: "a", corrected: true },
    { orderId: "b", corrected: true },
    { orderId: "c", corrected: false },
  ]);
});
