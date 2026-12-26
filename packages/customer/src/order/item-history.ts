/** История состава заказа глазами покупателя. Что можно показать, решил сервер; здесь — только раскладка по строкам. */
import type { OrderDetail } from "@shop/core/types";

export type ItemHistory = NonNullable<OrderDetail["itemHistory"]>;
export type HistoryEntry = ItemHistory["groups"][number]["entries"][number];
export type ReturnedLine = ItemHistory["returns"][number];

export interface LineHistory {
  entries: HistoryEntry[];
  returns: ReturnedLine[];
}

const NOTHING: LineHistory = { entries: [], returns: [] };

/** Поля может не быть: во время выкатки новый фронт бывает рядом со старым бэкендом. */
function historyOf(order: OrderDetail): ItemHistory | null {
  return order.itemHistory ?? null;
}

export function lineHistory(order: OrderDetail, itemId: number | null): LineHistory {
  const h = historyOf(order);
  if (!h || itemId == null) return NOTHING;
  return {
    entries: h.groups.filter((g) => g.itemId === itemId).flatMap((g) => g.entries),
    returns: h.returns.filter((r) => r.itemId === itemId),
  };
}

/** Чего в заказе больше нет и замены чему нет. */
export function goneEntries(order: OrderDetail): HistoryEntry[] {
  return historyOf(order)?.groups.filter((g) => g.itemId == null).flatMap((g) => g.entries) ?? [];
}

export function hasHistory(order: OrderDetail): boolean {
  const h = historyOf(order);
  return !!h && h.groups.length + h.returns.length > 0;
}

/** Сумма при оформлении, если состав её изменил. */
export function totalBefore(order: OrderDetail): number | null {
  const was = historyOf(order)?.initialTotalMinor ?? null;
  return was === order.totalMinor ? null : was;
}
