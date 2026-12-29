import { describe, expect, it } from "vitest";
import { chargeLabel, ratesNeeded, reduces, summaryMoney } from "./money";
import type { SupplyView } from "./types";

const order = (currency: string, payableMinor: number | null, total: string, problems: string[] = [], upload = "") => ({
  fields: { CURRENCY: currency, TOTAL: total, UPLOAD: upload },
  money: { payableMinor, goodsMinor: payableMinor, chargesMinor: 0, amounts: [], problems },
});
const view = (...orders: unknown[]) => ({ orders }) as unknown as SupplyView;

describe("деньги заказа", () => {
  it("«сошлось» только когда итог на скрине есть и совпал", () => {
    expect(summaryMoney(view(order("CNY", 1000, "10.00")))).toEqual({ minor: 1000, currency: "CNY", state: "ok" });
    expect(summaryMoney(view(order("CNY", 1000, "")))?.state).toBe("missing");
    expect(summaryMoney(view(order("CNY", 1000, "11.00", ["TOTAL_DIFFERS"])))?.state).toBe("differs");
    // Нет курса — другая забота: сама сумма заказа сошлась.
    expect(summaryMoney(view(order("CNY", 1000, "10.00", ["NO_RATE"])))?.state).toBe("ok");
  });

  it("складывает заказы только в одной валюте и без исключённых", () => {
    expect(summaryMoney(view(order("CNY", 1000, "10.00"), order("CNY", 500, "5.00")))?.minor).toBe(1500);
    expect(summaryMoney(view(order("CNY", 1000, "10.00"), order("USD", 500, "5.00")))).toBeNull();
    expect(summaryMoney(view(order("CNY", 1000, "10.00"), order("USD", 500, "5.00", [], "SKIP")))?.minor).toBe(1000);
  });

  it("гривне курс не нужен, одной валюте — один", () => {
    expect(ratesNeeded(view(order("UAH", 1, "1"), order("CNY", 1, "1"), order("CNY", 1, "1")))).toEqual(["CNY"]);
  });

  it("скидка уменьшает, учтённое в ценах так и подписано", () => {
    const coupon = { kind: "COUPON", text: "", amountMinor: 100, belongs: "INCLUDED" };
    expect(reduces(coupon)).toBe(true);
    expect(chargeLabel(coupon)).toBe("Купон · уже в ценах");
  });
});
