/** Зафиксированный заказ словами: на каком он этапе, сколько пришло и чего ждём. */
import { formatDayMonth } from "@shop/core/time";
import { units } from "./format";
import type { SupplyBoxHead, SupplyPosition, SupplyPutAside, SupplyView } from "./types";

export const waitingOf = (p: SupplyPosition) => (p.state === "ACTIVE" ? Math.max(0, (p.qty ?? 0) - p.received - p.replaced - p.closed) : 0);

export function orderSums(view: SupplyView): { units: number; received: number; aside: number; waiting: number } {
  return {
    units: view.sums.units,
    received: view.sums.received,
    aside: view.boxes.filter((b) => b.state === "POSTED").reduce((n, b) => n + b.putAside, 0),
    waiting: view.orders.flatMap((o) => o.positions).reduce((n, p) => n + waitingOf(p), 0),
  };
}

const ROAD: Record<SupplyView["transport"], string> = { ORDERED: "Заказ оформлен", IN_TRANSIT: "Поставка в пути", CUSTOMS: "Поставка на таможне" };

export interface OrderState {
  title: string;
  onHand: boolean;
  /** Показывать, сколько зачислено. */
  counts: boolean;
  /** Чего ждём дальше; null — ничего или коробку уже считают. */
  next: string | null;
}

export function orderState(view: SupplyView): OrderState {
  const onHand = view.fields.ON_HAND === "YES";
  const counting = view.boxes.some((b) => b.state === "COUNTING");
  const day = view.shipment?.to ?? view.shipment?.from;
  const next = counting ? null : day ? `Ожидаем ${formatDayMonth(day)}` : "Срок не указан";
  switch (view.phase) {
    case "PARTIAL":
      return { title: view.sums.received > 0 ? "Получена частично" : "Ждём товар", onHand, counts: true, next };
    case "RECEIVED":
      return { title: "Получена", onHand, counts: true, next: null };
    case "CANCELLED":
      return { title: "Заказ отменён", onHand, counts: false, next: null };
    case "MERGED":
      return { title: "Объединена с другой поставкой", onHand, counts: false, next: null };
    default:
      return { title: onHand ? "Товар на руках" : ROAD[view.transport], onHand, counts: true, next: onHand && !counting ? "Товар уже у вас" : next };
  }
}

export function boxText(b: SupplyBoxHead): string {
  switch (b.state) {
    case "COUNTING":
      return "Идёт пересчёт";
    case "REVERSED":
      return "Приход отменён";
    case "LEGACY":
      return "Принята в старом разделе";
    default:
      return [`Зачислено ${b.accepted}`, b.damaged > 0 && `брак ${b.damaged}`, b.putAside > 0 && `отложено ${b.putAside}`].filter(Boolean).join(" · ");
  }
}

const KIND: Record<SupplyPutAside["kind"], string> = { EXTRA: "Больше, чем в заказе", OTHER: "Этого товара нет в заказе", UNKNOWN: "Нет в магазине", DISPUTED: "Пересчёты не совпали" };
/** Почему вещь отложена. Спорное после уточнения уже не спорное, а просто без решения. */
export const asideKind = (x: Pick<SupplyPutAside, "kind" | "counted">) => (x.kind === "DISPUTED" && x.counted ? "Количество уточнили" : KIND[x.kind]);

/** Подпись над товаром в ведомости, когда заказ уже зафиксирован. */
export function receivedText(p: SupplyPosition): string {
  const left = waitingOf(p);
  const got = [p.received > 0 && `Получили ${units(p.received)}`, p.replaced > 0 && `замена ${p.replaced}`].filter(Boolean).join(" · ");
  if (left === 0) return got || "Больше не ждём";
  return got ? `${got} · ждём ${left}` : `Ждём ${units(left)}`;
}
