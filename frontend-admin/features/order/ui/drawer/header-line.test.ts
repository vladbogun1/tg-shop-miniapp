import { describe, expect, it } from "vitest";
import { formatShortDateTime, formatTime } from "@shop/core/time";
import { headerLine } from "./header-line";

const NOW = Date.parse("2026-12-29T12:00:00Z");
const order = (paymentDueAt: string, paymentPostponed = false) =>
  ({ paid: false, status: "NEW", totalMinor: 100, receivedMinor: 0, amountDueMinor: 100, paymentDueAt, currency: "UAH", admin: { paymentPostponed } }) as unknown as Parameters<typeof headerLine>[0];

describe("headerLine: срок оплаты", () => {
  it("обычный срок — только время", () => {
    const due = "2026-12-29T15:00:00Z";
    expect(headerLine(order(due), NOW)).toEqual({ text: `Оплатить до ${formatTime(due)} · осталось 3 ч`, tone: "warn" });
  });

  it("отложенный на дни — с датой, чтобы не читался как сегодняшний", () => {
    const due = "2027-01-01T12:00:00Z";
    expect(headerLine(order(due, true), NOW)).toEqual({ text: `Оплатить до ${formatShortDateTime(due)} · осталось 3 дн`, tone: "info" });
  });
});
