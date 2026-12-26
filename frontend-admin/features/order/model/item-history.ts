/** История состава заказа для админки: что рисовать под строкой, окна «Заменить» и «Убрать». Без React. */
import { formatDayMonth, formatTime } from "@shop/core/time";
import type { AdminOrderDetail, RemoveItemBody } from "../api";
import { codMinor } from "./status";

export type OrderItem = AdminOrderDetail["items"][number];
type ItemHistory = NonNullable<AdminOrderDetail["itemHistory"]>;
export type HistoryEntry = ItemHistory["groups"][number]["entries"][number];
export type ChangeReason = NonNullable<RemoveItemBody["reason"]>;

export const CHANGE_REASONS: { code: ChangeReason; label: string }[] = [
  { code: "OUT_OF_STOCK", label: "Нет в наличии" },
  { code: "CUSTOMER_ASKED", label: "Попросил покупатель" },
  { code: "MISTAKE", label: "Ошибка в заказе" },
];

/** Поля может не быть: во время выкатки админка бывает рядом со старым бэкендом. */
function groupsOf(order: AdminOrderDetail): ItemHistory["groups"] {
  return order.itemHistory?.groups ?? [];
}

export function entriesOf(order: AdminOrderDetail, itemId: number | null): HistoryEntry[] {
  return itemId == null ? [] : groupsOf(order).filter((g) => g.itemId === itemId).flatMap((g) => g.entries);
}

/** Чего в заказе больше нет: каждая группа — убранный товар и то, что стояло на его месте раньше. */
export function goneGroups(order: AdminOrderDetail): HistoryEntry[][] {
  return groupsOf(order).filter((g) => g.itemId == null).map((g) => g.entries);
}

export interface LineReturn {
  record: ReturnRecord;
  line: ReturnRecord["lines"][number];
}
type ReturnRecord = NonNullable<AdminOrderDetail["admin"]>["returns"][number];

/** Неотменённые возвраты и обмены строки (оставленное покупателю — не возврат). */
export function returnsOf(order: AdminOrderDetail, itemId: number | null): LineReturn[] {
  return (order.admin?.returns ?? [])
    .filter((record) => !record.cancelledAt)
    .flatMap((record) => record.lines.filter((l) => l.itemId === itemId && l.outcome !== "KEPT").map((line) => ({ record, line })));
}

export function hasItemHistory(order: AdminOrderDetail): boolean {
  return groupsOf(order).length > 0 || order.items.some((it) => returnsOf(order, it.id).length > 0);
}

/** Сумма при оформлении, если состав её изменил. */
export function initialTotal(order: AdminOrderDetail): number | null {
  const was = order.itemHistory?.initialTotalMinor ?? null;
  return was === order.totalMinor ? null : was;
}

/** «нет в наличии · Максим, 24 дек., 14:20»; без имени админа — это сделал сам покупатель. */
export function changeNote(e: HistoryEntry): string {
  const reason = CHANGE_REASONS.find((r) => r.code === e.reason)?.label.toLowerCase();
  return [reason, signed(e.admin?.name ?? "покупатель", e.at)].filter(Boolean).join(" · ");
}

export function signed(who: string | null, at: string): string {
  return [who, formatDayMonth(at), formatTime(at)].filter(Boolean).join(", ");
}

export function goodsName(e: Pick<HistoryEntry, "title" | "variantName" | "quantity">): string {
  const name = e.variantName ? `${e.title} (${e.variantName})` : (e.title ?? "");
  return e.quantity > 1 ? `${name} × ${e.quantity}` : name;
}

/** Добавили только что и покупателю не сказали: убирая такую позицию, писать ему не о чем. */
export function addedQuietly(order: AdminOrderDetail, itemId: number): boolean {
  const recent = order.itemHistory?.recentlyAddedIds ?? [];
  return recent.includes(itemId) && entriesOf(order, itemId).some((e) => e.kind === "ADDED" && !e.admin?.customerNotified);
}

/** Цена, по которой встанет новый товар: такой же уже есть в заказе — единицы добавятся к нему по его цене. */
export function priceInOrder(order: AdminOrderDetail, product: { id: string; priceMinor: number }, variantId: string | null, gift: boolean): number {
  const same = order.items.find((it) => it.productId === product.id && (it.variantId ?? null) === variantId && it.gift === gift);
  return same?.priceMinor ?? product.priceMinor;
}

/** Товар, добавленный только что: возможно, он и есть замена убираемого. Подарок вместо купленного — не замена. */
export function likelyReplacement(order: AdminOrderDetail, itemId: number): OrderItem | null {
  const removed = order.items.find((it) => it.id === itemId);
  const recent = order.itemHistory?.recentlyAddedIds ?? [];
  if (!removed || removed.caseRarity || recent.includes(itemId)) return null;
  const fits = (it: OrderItem) => it.id != null && recent.includes(it.id) && !it.caseRarity && it.gift === removed.gift;
  return order.items.filter(fits).pop() ?? null;
}

/** Итог, если вместо позиции в заказе будет `newLineMinor` (0 — позицию убрали). Скидка не больше суммы товаров. */
export function totalAfter(order: AdminOrderDetail, item: OrderItem, newLineMinor: number): number {
  const line = item.gift ? 0 : item.priceMinor * item.quantity;
  const subtotal = order.subtotalMinor - line + newLineMinor;
  return subtotal - Math.min(order.discountMinor, subtotal);
}

export type MoneyShift = { kind: "cod" | "overpaid" | "topUp"; minor: number; less?: boolean } | null;

/** Остаток собирает почта. Заказ с полной онлайн-оплатой (есть срок, предоплаты нет) наложки не имеет, даже пока не оплачен. */
function paysOnDelivery(order: AdminOrderDetail): boolean {
  const fullOnline = !!order.paymentDueAt && !(order.prepaymentMinor > 0) && !order.balanceOnDelivery;
  return order.deliveryMethod === "NOVA_POSHTA" && !fullOnline;
}

/**
 * Сколько оплатившему доплатить онлайн при новом итоге — как на сервере (OrderMoney.amountDueMinor): не больше
 * предоплаты, от всего полученного, без вычета возвратов. Заказ НП без срока оплаты и с остатком на почту доплатит там.
 */
function topUpAfter(order: AdminOrderDetail, after: number): number {
  const atBranch = order.deliveryMethod === "NOVA_POSHTA" && (!order.paymentDueAt || order.balanceOnDelivery);
  // «Наличными при получении»: остаток берут при выдаче, онлайн доплачивать нечего.
  if (order.receivedMinor <= 0 || atBranch || order.paymentOnDelivery) return 0;
  const dueOnline = order.prepaymentMinor > 0 ? Math.min(order.prepaymentMinor, after) : after;
  return Math.max(0, dueOnline - order.receivedMinor);
}

/** Что смена суммы значит для денег: наложка другая, покупатель переплатил или должен доплатить. */
export function moneyShift(order: AdminOrderDetail, after: number): MoneyShift {
  const delta = after - order.totalMinor;
  if (delta === 0) return null;
  const held = order.receivedMinor - (order.refundedMinor ?? 0);
  if (after < held) return { kind: "overpaid", minor: held - after };
  const topUp = topUpAfter(order, after);
  if (topUp > 0) return { kind: "topUp", minor: topUp };
  if (paysOnDelivery(order)) {
    const cod = codMinor({ ...order, totalMinor: after }) - codMinor(order);
    return cod === 0 ? null : { kind: "cod", minor: Math.abs(cod), less: cod < 0 };
  }
  return null;
}
