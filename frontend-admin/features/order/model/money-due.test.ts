import { describe, expect, it } from "vitest";
import { moneyDue } from "./money-due";

// 998 ₴, получено 100 ₴, «Своя сумма» 300 ₴.
const order = (over = {}) =>
  ({
    status: "APPROVED", paid: true, totalMinor: 99_800, receivedMinor: 10_000, prepaymentMinor: 40_000, amountDueMinor: 30_000,
    paymentDueAt: "2027-01-02T12:00:00Z", balanceOnDelivery: false, deliveryMethod: "NOVA_POSHTA", ...over,
  }) as unknown as Parameters<typeof moneyDue>[0];

describe("moneyDue", () => {
  it("обязательная доплата не входит в наложку", () => {
    expect(moneyDue(order())).toEqual({ onlineMinor: 30_000, onDeliveryMinor: 59_800 });
  });

  it("доплата по желанию: не внесут — вся сумма на почте", () => {
    expect(moneyDue(order({ balanceOnDelivery: true }))).toEqual({ onlineMinor: 0, onDeliveryMinor: 89_800 });
  });

  it("обычная предоплата: онлайн ничего не ждём", () => {
    expect(moneyDue(order({ prepaymentMinor: 10_000, amountDueMinor: 0 }))).toEqual({ onlineMinor: 0, onDeliveryMinor: 89_800 });
  });
});
