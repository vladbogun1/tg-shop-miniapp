import { describe, expect, it } from "vitest";
import { canChangeTerms, mayBeOptional, termsModes, termsPlan, type TermsChoice, type TermsOrder } from "./payment-terms";

/** Заказ на 2 600 ₴ с внесённой предоплатой 100 ₴. */
const prepaid: TermsOrder = {
  status: "APPROVED",
  totalMinor: 260_000,
  receivedMinor: 10_000,
  prepaymentMinor: 10_000,
  paid: true,
  deliveryMethod: "NOVA_POSHTA",
  exchangeOfId: null,
  refundedMinor: 0,
  balanceOnDelivery: false,
};
const unpaid: TermsOrder = { ...prepaid, status: "NEW", receivedMinor: 0, paid: false };
const choice = (over: Partial<TermsChoice>): TermsChoice => ({ mode: "FULL", amountMinor: 0, optional: false, ...over });

describe("termsPlan", () => {
  it("полная: весь остаток онлайн, наложки нет", () => {
    expect(termsPlan(prepaid, choice({}))).toEqual({ receivedMinor: 10_000, onlineMinor: 250_000, onDeliveryMinor: 0, optional: false, same: false });
  });

  it("своя сумма: остальное наложкой; ноль и больше остатка не принимаются", () => {
    expect(termsPlan(prepaid, choice({ mode: "CUSTOM", amountMinor: 50_000 }))).toMatchObject({ onlineMinor: 50_000, onDeliveryMinor: 200_000 });
    expect(termsPlan(prepaid, choice({ mode: "CUSTOM" }))).toBeNull();
    expect(termsPlan(prepaid, choice({ mode: "CUSTOM", amountMinor: 250_001 }))).toBeNull();
  });

  it("без предоплаты онлайн просим не меньше 100 ₴", () => {
    expect(termsPlan(unpaid, choice({ mode: "CUSTOM", amountMinor: 9_999 }))).toBeNull();
    expect(termsPlan(unpaid, choice({ mode: "REST_ON_DELIVERY" }))).toMatchObject({ onlineMinor: 10_000, onDeliveryMinor: 250_000, same: true });
  });

  it("узнаёт нынешние условия", () => {
    expect(termsPlan(prepaid, choice({ mode: "REST_ON_DELIVERY" }))?.same).toBe(true);
    const full = { ...prepaid, prepaymentMinor: 0, balanceOnDelivery: true };
    expect(termsPlan(full, choice({ optional: true }))?.same).toBe(true);
    expect(termsPlan(full, choice({ optional: false }))?.same).toBe(false);
    expect(termsPlan({ ...unpaid, prepaymentMinor: 0, paymentOnDelivery: true }, choice({}))?.same).toBe(false);
  });

  it("«по желанию» не достаётся гостю, неоплаченному и самовывозу", () => {
    expect(termsPlan(prepaid, choice({ optional: true }))?.optional).toBe(true);
    for (const o of [{ ...prepaid, admin: { guest: true } }, unpaid, { ...prepaid, deliveryMethod: "PICKUP" as const }]) {
      expect(mayBeOptional(o)).toBe(false);
      expect(termsPlan(o, choice({ optional: true }))?.optional).toBe(false);
    }
  });
});

describe("когда менять можно", () => {
  it("до отправки, пока есть остаток, без обмена, возвратов и архива", () => {
    expect(canChangeTerms(prepaid)).toBe(true);
    const no: Partial<TermsOrder>[] = [
      { status: "SHIPPED" },
      { receivedMinor: 260_000 },
      { exchangeOfId: "x" },
      { refundedMinor: 100 },
      { admin: { archivedAt: "2027-01-01T00:00:00Z" } },
    ];
    for (const over of no) expect(canChangeTerms({ ...prepaid, ...over })).toBe(false);
  });

  it("самовывозу — только полная оплата", () => {
    expect(termsModes({ ...prepaid, deliveryMethod: "PICKUP" })).toEqual(["FULL"]);
    expect(termsModes(prepaid)).toHaveLength(3);
  });
});
