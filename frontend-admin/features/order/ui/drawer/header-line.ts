/** Вторая строка шапки карточки: что срочного про деньги (дедлайн оплаты, наложка) — чистые правила. */
import { codMinor, paymentState } from "@shop/core/orders";
import { formatShortDateTime, formatTime, nowMs } from "@shop/core/time";
import { isOverdue, timeLeft } from "@/features/payment";
import { money } from "@/lib/money";
import type { AdminOrderDetail } from "../../api";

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
  const cod = codMinor(order);
  if (order.deliveryMethod === "NOVA_POSHTA" && cod > 0 && order.status !== "REJECTED") {
    return { text: `Наложка ${money(cod, order.currency)}`, tone: "neutral" };
  }
  return null;
}
