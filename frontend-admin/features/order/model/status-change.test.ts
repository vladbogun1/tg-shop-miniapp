import { describe, expect, it } from "vitest";
import { buildStatusPayload, cleanTtn, heldMoney, isStatusInvalid, REASONS, ttnLooksWrong, ttnNeeded } from "./status-change";

const base = { hasOrder: true, needsTtn: false, ttnClean: "", needsReason: false, code: null, reason: "" } as const;

describe("isStatusInvalid", () => {
  it("без заказа нельзя", () => {
    expect(isStatusInvalid({ ...base, hasOrder: false })).toBe(true);
  });
  it("для отправки нужна ТТН", () => {
    expect(isStatusInvalid({ ...base, needsTtn: true })).toBe(true);
    expect(isStatusInvalid({ ...base, needsTtn: true, ttnClean: "20450000000000" })).toBe(false);
  });
  it("для отклонения нужна причина, для «Другое» ещё и текст", () => {
    expect(isStatusInvalid({ ...base, needsReason: true })).toBe(true);
    expect(isStatusInvalid({ ...base, needsReason: true, code: "OTHER", reason: " " })).toBe(true);
    expect(isStatusInvalid({ ...base, needsReason: true, code: "OTHER", reason: "x" })).toBe(false);
    expect(isStatusInvalid({ ...base, needsReason: true, code: "RETURNED" })).toBe(false);
  });
});

describe("ТТН и причины", () => {
  it("убирает пробелы", () => {
    expect(cleanTtn(" 2045 0000 \t0000 00")).toBe("20450000000000");
  });
  it("подсказка о формате только при вводе", () => {
    expect(ttnLooksWrong(true, "")).toBe(false);
    expect(ttnLooksWrong(true, "123")).toBe(true);
    expect(ttnLooksWrong(true, "20450000000000")).toBe(false);
    expect(ttnLooksWrong(false, "123")).toBe(false);
  });
  it("системные причины не предлагаются", () => {
    expect(REASONS).not.toContain("PAYMENT_TIMEOUT");
    expect(REASONS).not.toContain("MERGED");
  });
});

describe("buildStatusPayload", () => {
  const args = {
    ttnClean: "20450000000000",
    code: "RETURNED" as const,
    reason: " почему ",
    restock: true,
    inTransit: false,
    shippedReject: false,
  };
  it("отправка — только ТТН", () => {
    expect(buildStatusPayload({ ...args, target: "SHIPPED" })).toEqual({ status: "SHIPPED", trackingNumber: args.ttnClean });
  });
  it("отклонение — причина и склад", () => {
    expect(buildStatusPayload({ ...args, target: "REJECTED" })).toEqual({
      status: "REJECTED",
      rejectReasonCode: "RETURNED",
      rejectReason: "почему",
      restock: true,
    });
  });
  it("едет назад — склад не трогаем, метка возврата", () => {
    expect(buildStatusPayload({ ...args, target: "REJECTED", shippedReject: true, inTransit: true })).toEqual({
      status: "REJECTED",
      rejectReasonCode: "RETURNED",
      rejectReason: "почему",
      returnInTransit: true,
    });
  });
});

describe("heldMoney", () => {
  it("удерживается не больше 100 ₴, остальное к возврату", () => {
    expect(heldMoney(10_000, 10_000)).toEqual({ keptMinor: 10_000, backMinor: 0 });
    expect(heldMoney(60_000, 60_000)).toEqual({ keptMinor: 10_000, backMinor: 50_000 });
  });
  it("без предоплаты решает журнал денег на сервере", () => {
    expect(heldMoney(50_000, 0)).toBeNull();
    expect(heldMoney(50_000, undefined)).toBeNull();
  });
});

describe("самовывоз без ТТН", () => {
  it("ТТН нужна только посылке Новой почты", () => {
    expect(ttnNeeded("SHIPPED", "NOVA_POSHTA")).toBe(true);
    expect(ttnNeeded("SHIPPED", "PICKUP")).toBe(false);
    expect(ttnNeeded("DELIVERED", "NOVA_POSHTA")).toBe(false);
  });
  it("«Отправлен» без номера — без trackingNumber в теле", () => {
    expect(
      buildStatusPayload({ target: "SHIPPED", ttnClean: "", code: null, reason: "", restock: true, inTransit: false, shippedReject: false }),
    ).toEqual({ status: "SHIPPED" });
  });
});
