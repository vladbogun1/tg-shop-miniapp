/**
 * Что показать на карточке заказа: состав и сумма (в «Едет назад» — только то, что едет) и короткие подписи
 * чипов для узкой колонки доски. Полный текст чипа — в подсказке. Без React.
 */
import { PAYMENT_STATE_LABEL, payableMinor, paymentState, type PaymentState } from "@shop/core/orders";
import { stageLabel } from "@/features/delivery";
import { money } from "@/lib/money";
import type { AdminOrderCard, CardLine } from "../api";
import { returningMinor } from "./status";

export interface CardView {
  lines: CardLine[];
  units: number;
  amountMinor: number;
  /** Подсказка на сумме: сколько едет назад или не выкуплено. */
  amountTitle?: string;
  /** Подсказка на фото: все позиции. */
  linesTitle: string;
}

export function cardView(order: AdminOrderCard, returning = false): CardView {
  const all = order.lines ?? [];
  const lines = returning ? all.filter((l) => l.returning > 0) : all;
  // Partial pickup: the card shows what the customer actually pays, the tooltip — the full order.
  // In «Едет назад» it is what is travelling back instead (the refused units, at the price paid).
  const backMinor = returning ? returningMinor(order) : 0;
  return {
    lines,
    units: returning ? (order.returningUnits ?? 0) : order.itemsCount,
    amountMinor: backMinor > 0 ? backMinor : payableMinor(order),
    amountTitle: amountTitle(order, backMinor),
    linesTitle: lines.map((l) => lineTitle(l, returning)).join("\n"),
  };
}

function lineTitle(l: CardLine, returning: boolean): string {
  const back = !returning && (l.returned ?? 0) > 0 ? ` (возвращено ${l.returned})` : "";
  return `${l.gift ? "🎁 " : ""}${l.title} ×${returning ? l.returning : l.quantity}${back}`;
}

function amountTitle(order: AdminOrderCard, backMinor: number): string | undefined {
  const uncollected = order.uncollectedMinor ?? 0;
  const total = money(order.totalMinor, order.currency);
  if (backMinor > 0) return `Едет назад товара на ${money(backMinor, order.currency)} (заказ на ${total})`;
  if (uncollected > 0) return `Заказ на ${total}, не выкуплено на почте ${money(uncollected, order.currency)}`;
  return undefined;
}

/** Состояние оплаты целиком: состояние, способ и сколько ещё получить. */
export function paymentHint(order: AdminOrderCard): { state: PaymentState; title: string } {
  const state = paymentState(order);
  const title = [PAYMENT_STATE_LABEL[state], order.paymentOptionTitle].filter(Boolean).join(" · ");
  if (state !== "PARTIAL" || order.status === "REJECTED") return { state, title };
  const left = payableMinor(order) - (order.receivedMinor ?? 0);
  return { state, title: `${title}\nОсталось получить ${money(left, order.currency)}` };
}

/** Стадии НП, чьё полное имя не помещается рядом с оплатой. */
const STAGE_SHORT: Record<string, string> = { CREATED: "ТТН", NOT_FOUND: "ТТН?", CANCELLED: "ТТН отм.", RETURNING: "Назад" };

/** «В пути · ТТН 2045…». */
function parcelTitle(order: AdminOrderCard): string {
  return [order.shipmentStage && stageLabel(order.shipmentStage), order.trackingNumber && `ТТН ${order.trackingNumber}`].filter(Boolean).join(" · ");
}

/** null — стадию не показывать: её нет, или её уже говорит чип возврата (стадия и ТТН — в его подсказке). */
export function stageHint(order: AdminOrderCard, returning = false): { stage: string; text: string; title: string } | null {
  const stage = order.shipmentStage;
  if (!stage || returning) return null;
  if (stage === "RECEIVED" && (order.returnedUnits ?? 0) > 0) return null;
  return {
    stage,
    text: STAGE_SHORT[stage] ?? stageLabel(stage),
    title: parcelTitle(order),
  };
}

export function backHint(order: AdminOrderCard, units: number, returning = false): { text: string; title: string } | null {
  const hint = backText(order, units, returning);
  return hint && { text: hint.text, title: [hint.title, parcelTitle(order)].filter(Boolean).join("\n") };
}

function backText(order: AdminOrderCard, units: number, returning: boolean): { text: string; title: string } | null {
  const all = order.itemsCount;
  const returned = order.returnedUnits ?? 0;
  if (returning) return { text: units === all ? "Вся" : `${units} из ${all}`, title: units === all ? "Едет назад вся посылка" : `Едет назад ${units} из ${all} шт.` };
  if (order.returnStatus === "IN_TRANSIT") return { text: "Едет назад", title: "Возврат в пути на склад" };
  if (order.returnStatus === "RECEIVED" && order.status === "REJECTED") return { text: "Вернулась", title: "Отказ: посылка вернулась, товар принят на склад" };
  if (returned <= 0) return null;
  return returned >= all ? { text: "Возврат", title: "Покупатель вернул весь заказ" } : { text: `${returned} из ${all}`, title: `Покупатель вернул ${returned} из ${all} шт.` };
}
