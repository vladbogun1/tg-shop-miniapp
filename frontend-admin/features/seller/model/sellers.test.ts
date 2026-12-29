import { describe, expect, it } from "vitest";
import { amountMinor, cashierActions, cashierText, leftText, limitBar, ordersText, planForm, planOf, sharePercent } from "./sellers";
import type { Cashier } from "./types";

const money = (over: object) => ({ receivedMinor: 0, expectedMinor: 0, otherIncomeMinor: 0, limitMinor: 100_00 as number | null, leftMinor: 100_00 as number | null, ...over });
const cashier = (over: Partial<Cashier>): Cashier => ({
  sellerId: "1", sellerName: "Первый", own: true, server: false, first: false, working: true, keyTail: "abcd", merchantName: "Shop", taxCodes: "", ...over,
});

describe("шкала лимита", () => {
  it("без лимита шкалы нет", () => {
    expect(limitBar(money({ limitMinor: null, leftMinor: null }))).toBeNull();
  });

  it("получено и ожидается вместе не вылезают за край", () => {
    expect(limitBar(money({ receivedMinor: 50_00, otherIncomeMinor: 10_00, expectedMinor: 20_00, leftMinor: 20_00 }))).toEqual({ gotPct: 60, expectedPct: 20, state: "ok" });
    expect(limitBar(money({ receivedMinor: 95_00, expectedMinor: 20_00, leftMinor: -15_00 }))).toEqual({ gotPct: 95, expectedPct: 5, state: "over" });
    expect(limitBar(money({ receivedMinor: 92_00, leftMinor: 8_00 }))?.state).toBe("near");
  });

  it("остаток словами", () => {
    expect(leftText(8_00)).toBe("Осталось 8\u00a0₴");
    expect(leftText(-15_00)).toBe("Лимит превышен на 15\u00a0₴");
  });
});

describe("доля и план", () => {
  it("доля — часть от суммы долей", () => {
    expect(sharePercent({ share: 1 }, [{ share: 1 }, { share: 1 }])).toBe(50);
    expect(sharePercent({ share: 0 }, [{ share: 0 }])).toBe(0);
  });

  it("сумма с пробелами и копейками; пусто — нет лимита; мусор — ошибка", () => {
    expect(amountMinor("7 211 598,50")).toBe(721159850);
    expect(amountMinor(" ")).toBeNull();
    expect(amountMinor("12а")).toBeUndefined();
    expect(planOf({ share: "1", limit: "", other: "" })).toEqual({ share: 1, otherIncomeMinor: 0 });
    expect(planOf({ share: "101", limit: "", other: "" })).toBeNull();
    expect(planOf({ share: "1", limit: "x", other: "" })).toBeNull();
    expect(planForm({ share: 2, limitMinor: 100_00, otherIncomeMinor: 0 })).toEqual({ share: "2", limit: "100", other: "" });
  });
});

describe("касса", () => {
  it("своя, серверная, нет своей", () => {
    expect(cashierText(cashier({}), undefined)).toBe("Своя касса ···· abcd · Shop");
    expect(cashierText(cashier({ own: false }), cashier({}))).toBe("Своей кассы нет: деньги за заказы приходят в кассу «Первый»");
    expect(cashierActions(cashier({ server: true }))).toEqual(["check"]);
    expect(cashierActions(cashier({ own: false, working: false }))).toEqual(["token"]);
    expect(cashierActions(cashier({ working: false }))).toEqual(["token", "taxCodes"]);
  });

  it("склонение", () => {
    expect([1, 3, 12, 25].map(ordersText)).toEqual(["1 заказ", "3 заказа", "12 заказов", "25 заказов"]);
  });
});
