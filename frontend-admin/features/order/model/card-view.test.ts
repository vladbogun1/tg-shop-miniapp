import { describe, expect, it } from "vitest";
import type { AdminOrderCard } from "../api";
import { backHint, cardView, paymentHint, stageHint } from "./card-view";

const line = (extra: Record<string, unknown> = {}) => ({ title: "Мышь", quantity: 2, returned: 0, returning: 0, returningMinor: 0, gift: false, ...extra });
const order = (extra: Record<string, unknown> = {}) =>
  ({ status: "SHIPPED", totalMinor: 310000, currency: "UAH", itemsCount: 2, paid: true, receivedMinor: 10000, lines: [line()], paymentOptionTitle: "Предоплата 100 грн онлайн", ...extra }) as unknown as AdminOrderCard;
const plain = (s?: string) => s?.replace(/[\u00a0\u202f]/g, " ");

describe("cardView", () => {
  it("обычная карточка: весь заказ и сумма к оплате", () => {
    const v = cardView(order({ uncollectedMinor: 60000 }));
    expect([v.units, v.amountMinor]).toEqual([2, 250000]);
    expect(plain(v.amountTitle)).toContain("не выкуплено на почте 600");
    expect(v.linesTitle).toBe("Мышь ×2");
  });

  it("«Едет назад»: только то, что едет", () => {
    const v = cardView(order({ returningUnits: 1, lines: [line({ returning: 1, returningMinor: 155000 }), line({ title: "Коврик" })] }), true);
    expect([v.units, v.amountMinor, v.lines.length, v.linesTitle]).toEqual([1, 155000, 1, "Мышь ×1"]);
  });
});

describe("подписи чипов", () => {
  it("у предоплаты в подсказке — способ и остаток", () => {
    const h = paymentHint(order());
    expect(h.state).toBe("PARTIAL");
    expect(plain(h.title)).toMatch(/^Частично оплачен · Предоплата 100 грн онлайн\nОсталось получить 3 000/);
  });

  it("у отклонённого заказа остаток не ждём", () => {
    expect(paymentHint(order({ status: "REJECTED" })).title).not.toContain("Осталось");
  });

  it("стадия: короткое слово, полное и номер — в подсказке", () => {
    expect(stageHint(order({ shipmentStage: "CREATED", trackingNumber: "2045" }))).toEqual({ stage: "CREATED", text: "ТТН", title: "ТТН создана · ТТН 2045" });
    expect(stageHint(order({ shipmentStage: "ARRIVED" }))?.text).toBe("В отделении");
    expect(stageHint(order())).toBeNull();
  });

  it("стадия скрыта, только когда её повторяет колонка или возврат полученной посылки", () => {
    expect(stageHint(order({ shipmentStage: "RETURNING" }), true)).toBeNull();
    expect(stageHint(order({ shipmentStage: "RECEIVED", returnedUnits: 1 }))).toBeNull();
    expect(stageHint(order({ shipmentStage: "IN_TRANSIT", returnedUnits: 1 }))).not.toBeNull();
  });

  it("возврат", () => {
    expect(backHint(order(), 2, true)?.text).toBe("Вся");
    expect(backHint(order(), 1, true)?.text).toBe("1 из 2");
    expect(backHint(order({ returnedUnits: 2 }), 2)?.text).toBe("Возврат");
    expect(backHint(order({ status: "REJECTED", returnStatus: "RECEIVED" }), 2)?.text).toBe("Вернулась");
    expect(backHint(order(), 2)).toBeNull();
    // Стадия здесь не показана чипом — номер ТТН остаётся в подсказке.
    expect(backHint(order({ shipmentStage: "RETURNING", trackingNumber: "2045" }), 2, true)?.title).toBe("Едет назад вся посылка\nВозвращается · ТТН 2045");
  });
});
