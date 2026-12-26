import { describe, expect, it } from "vitest";
import type { AdminOrderDetail } from "../api";
import { addedQuietly, entriesOf, goneGroups, hasItemHistory, initialTotal, likelyReplacement, moneyShift, priceInOrder, returnsOf, totalAfter } from "./item-history";

const item = (id: number, priceMinor: number, more = {}) => ({ id, title: `T${id}`, priceMinor, quantity: 1, gift: false, caseRarity: null, ...more });
const order = (more = {}) =>
  ({
    items: [item(1, 650_00), item(2, 150_00)],
    subtotalMinor: 800_00,
    discountMinor: 0,
    totalMinor: 800_00,
    receivedMinor: 0,
    deliveryMethod: "PICKUP",
    itemHistory: null,
    admin: { returns: [] },
    ...more,
  }) as unknown as AdminOrderDetail;
const history = (more = {}) => ({ groups: [], initialTotalMinor: null, returns: [], recentlyAddedIds: [], ...more });

describe("ветки", () => {
  it("свои у каждой строки, убранное — отдельно", () => {
    const o = order({
      itemHistory: history({
        groups: [
          { itemId: 2, entries: [{ title: "Коврик" }] },
          { itemId: null, entries: [{ title: "Карта" }] },
        ],
        initialTotalMinor: 1_300_00,
      }),
    });
    expect(entriesOf(o, 2)).toHaveLength(1);
    expect(entriesOf(o, 1)).toEqual([]);
    expect(goneGroups(o)).toHaveLength(1);
    expect(hasItemHistory(o)).toBe(true);
    expect(initialTotal(o)).toBe(1_300_00);
    expect(initialTotal({ ...o, totalMinor: 1_300_00 })).toBeNull();
  });

  it("старый бэкенд поля не присылает — истории нет", () => {
    const o = order({ itemHistory: undefined, admin: undefined });
    expect(hasItemHistory(o)).toBe(false);
    expect(initialTotal(o)).toBeNull();
  });

  it("возвраты: отменённые и оставленные покупателю не считаем", () => {
    const line = (outcome: string) => ({ itemId: 1, quantity: 1, outcome });
    const o = order({
      admin: { returns: [{ cancelledAt: "x", lines: [line("RESTOCK")] }, { cancelledAt: null, lines: [line("KEPT"), line("DEFECT")] }] },
    });
    expect(returnsOf(o, 1).map((r) => r.line.outcome)).toEqual(["DEFECT"]);
  });
});

describe("«это замена?»", () => {
  it("предлагаем товар, добавленный только что, но не сам убираемый и не приз кейса", () => {
    const o = order({ itemHistory: history({ recentlyAddedIds: [2] }) });
    expect(likelyReplacement(o, 1)?.id).toBe(2);
    expect(likelyReplacement(o, 2)).toBeNull();
    expect(likelyReplacement(order(), 1)).toBeNull();
    const prize = order({ items: [item(1, 1), item(2, 0, { caseRarity: "RARE" })], itemHistory: history({ recentlyAddedIds: [2] }) });
    expect(likelyReplacement(prize, 1)).toBeNull();
    const sticker = order({ items: [item(1, 1), item(2, 0, { gift: true })], itemHistory: history({ recentlyAddedIds: [2] }) });
    expect(likelyReplacement(sticker, 1)).toBeNull();
  });

  it("только что добавленное тихо убираем тоже тихо", () => {
    const added = (customerNotified: boolean) =>
      order({
        itemHistory: history({ recentlyAddedIds: [2], groups: [{ itemId: 2, entries: [{ kind: "ADDED", admin: { customerNotified } }] }] }),
      });
    expect(addedQuietly(added(false), 2)).toBe(true);
    expect(addedQuietly(added(true), 2)).toBe(false);
    expect(addedQuietly(added(false), 1)).toBe(false);
  });
});

describe("итог до и после", () => {
  it("такой же товар уже в заказе — новые штуки встанут по его цене", () => {
    const o = order({ items: [item(1, 1), item(2, 100_00, { productId: "p", variantId: null })] });
    expect(priceInOrder(o, { id: "p", priceMinor: 120_00 }, null, false)).toBe(100_00);
    expect(priceInOrder(o, { id: "p", priceMinor: 120_00 }, null, true)).toBe(120_00);
    expect(priceInOrder(o, { id: "p", priceMinor: 120_00 }, "v", false)).toBe(120_00);
  });

  it("вычитает старую строку, прибавляет новую, скидка не больше суммы", () => {
    const o = order({ discountMinor: 200_00, totalMinor: 600_00 });
    expect(totalAfter(o, o.items[0]!, 150_00)).toBe(100_00);
    expect(totalAfter(o, o.items[0]!, 0)).toBe(0);
    expect(totalAfter(order(), item(3, 500_00, { gift: true }) as never, 0)).toBe(800_00);
  });

  it("переплата и доплата у оплаченного, ничего — у неоплаченного самовывоза", () => {
    const paid = order({ receivedMinor: 800_00 });
    expect(moneyShift(paid, 300_00)).toEqual({ kind: "overpaid", minor: 500_00 });
    expect(moneyShift(paid, 900_00)).toEqual({ kind: "topUp", minor: 100_00 });
    expect(moneyShift(order(), 300_00)).toBeNull();
    expect(moneyShift({ ...paid, paymentOnDelivery: true }, 900_00)).toBeNull();
    expect(moneyShift(paid, 800_00)).toBeNull();
  });

  it("уже возвращённое покупателю переплатой не считается", () => {
    const refunded = order({ receivedMinor: 800_00, refundedMinor: 500_00, totalMinor: 300_00 });
    expect(moneyShift(refunded, 200_00)).toEqual({ kind: "overpaid", minor: 100_00 });
    expect(moneyShift(refunded, 400_00)).toBeNull();
    expect(moneyShift(refunded, 900_00)).toEqual({ kind: "topUp", minor: 100_00 });
  });

  it("предоплата получена: онлайн доплачивать нечего", () => {
    const pickup = order({ prepaymentMinor: 200_00, receivedMinor: 200_00 });
    expect(moneyShift(pickup, 900_00)).toBeNull();
    const paidInFull = order({ deliveryMethod: "NOVA_POSHTA", prepaymentMinor: 200_00, receivedMinor: 800_00 });
    expect(moneyShift(paidInFull, 900_00)).toEqual({ kind: "cod", minor: 100_00, less: false });
  });

  it("предоплата получена не вся: растёт онлайн-часть, а не наложка", () => {
    const np = order({ deliveryMethod: "NOVA_POSHTA", paymentDueAt: "2026-12-26T10:00:00Z", prepaymentMinor: 200_00, totalMinor: 100_00, receivedMinor: 100_00 });
    expect(moneyShift(np, 180_00)).toEqual({ kind: "topUp", minor: 80_00 });
    expect(moneyShift({ ...np, balanceOnDelivery: true }, 180_00)).toEqual({ kind: "cod", minor: 80_00, less: false });
  });

  it("наложка — только там, где её собирает почта", () => {
    const np = { deliveryMethod: "NOVA_POSHTA", prepaymentMinor: 0 };
    expect(moneyShift(order(np), 300_00)).toEqual({ kind: "cod", minor: 500_00, less: true });
    expect(moneyShift(order({ ...np, paymentDueAt: "2026-12-26T10:00:00Z" }), 300_00)).toBeNull();
    expect(moneyShift(order({ ...np, paymentDueAt: "2026-12-26T10:00:00Z", prepaymentMinor: 100_00 }), 900_00)).toEqual({ kind: "cod", minor: 100_00, less: false });
  });
});
