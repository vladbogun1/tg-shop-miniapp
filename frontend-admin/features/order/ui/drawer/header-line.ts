/** Вторая строка шапки карточки: что срочного про деньги (дедлайн оплаты, наложка) — чистые правила. */
import { paymentState } from "@shop/core/orders";
import { formatShortDateTime, formatTime, nowMs } from "@shop/core/time";
import { isOverdue, timeLeft } from "@/features/payment";
import { money } from "@/lib/money";
import type { AdminOrderDetail } from "../../api";
import { moneyDue } from "../../model/money-due";

export interface HeaderLine {
  text: string;
  tone: "warn" | "info" | "danger" | "neutral";
}

const DAY_MS = 86_400_000;

type Source = Pick<
  AdminOrderDetail,
  | "paid"
  | "status"
  | "totalMinor"
  | "receivedMinor"
  | "uncollectedMinor"
  | "amountDueMinor"
  | "paymentDueAt"
  | "deliveryMethod"
  | "currency"
  | "admin"
  | "prepaymentMinor"
  | "exchangeOfId"
  | "balanceOnDelivery"
>;

/**
 * «Оплатить до 14:30 · осталось 2 ч» пока заказ ждёт оплату онлайн; иначе «Наложка N» при доставке Новой почтой.
 * Нет срочного — null (строку не рисуем).
 */
export function headerLine(order: Source, now = nowMs()): HeaderLine | null {
  if (paymentState(order) === "AWAITING" && order.paymentDueAt) {
    const due = order.paymentDueAt;
    if (isOverdue(due, now))
      return {
        text: `Оплатить до ${formatShortDateTime(due)} · просрочено`,
        tone: "danger",
      };
    const left = timeLeft(due, now);
    // Отложенный срок — через несколько дней: одно время читалось бы как «сегодня».
    const until = Date.parse(due) - now > DAY_MS ? formatShortDateTime(due) : formatTime(due);
    return {
      text: `Оплатить до ${until}${left ? ` · осталось ${left}` : ""}`,
      tone: order.admin?.paymentPostponed ? "info" : "warn",
    };
  }
  const { onlineMinor, onDeliveryMinor: cod } = moneyDue(order);
  if (onlineMinor > 0) {
    const rest = order.deliveryMethod === "NOVA_POSHTA" && cod > 0 ? ` · наложка ${money(cod, order.currency)}` : "";
    return { text: `Ждём онлайн ${money(onlineMinor, order.currency)}${rest}`, tone: "warn" };
  }
  if (order.deliveryMethod === "NOVA_POSHTA" && cod > 0 && order.status !== "REJECTED") {
    return { text: `Наложка ${money(cod, order.currency)}`, tone: "neutral" };
  }
  return null;
}
