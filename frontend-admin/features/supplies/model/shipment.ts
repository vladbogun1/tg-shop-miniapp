/** Зафиксированный заказ словами: на каком он этапе, сколько пришло и чего ждём. */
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

/** У отменённых и объединённых поставок прихода не было: ни денег, ни продаж у них нет. */
export const placed = (view: SupplyView) => view.phase === "FIXED" || view.phase === "PARTIAL" || view.phase === "RECEIVED";
/** Поставку завели переносом, а строки вернули обратно: возвращать в ней нечего. */
export const emptied = (view: SupplyView) => view.phase === "CANCELLED" && view.sums.lines === 0;

const ROAD: Record<SupplyView["transport"], string> = { ORDERED: "Заказ оформлен", IN_TRANSIT: "Поставка в пути", CUSTOMS: "Поставка на таможне" };

export interface OrderState {
  title: string;
  onHand: boolean;
  /** Показывать, сколько зачислено. */
  counts: boolean;
}

export function orderState(view: SupplyView): OrderState {
  const onHand = view.fields.ON_HAND === "YES";
  switch (view.phase) {
    case "PARTIAL":
      return { title: view.sums.received > 0 ? "Получена частично" : "Ждём товар", onHand, counts: true };
    case "RECEIVED":
      return { title: "Получена", onHand, counts: true };
    case "CANCELLED":
      return { title: emptied(view) ? "Строки вернулись в свою поставку" : "Заказ отменён", onHand, counts: false };
    case "MERGED":
      return { title: "Объединена с другой поставкой", onHand, counts: false };
    default:
      return { title: onHand ? "Товар на руках" : ROAD[view.transport], onHand, counts: true };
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
