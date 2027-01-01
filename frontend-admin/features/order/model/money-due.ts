/** Сколько ещё собрать и где: онлайн-доплата и остаток при получении — одни числа для шапки, «Оплаты» и итогов. */
import { codMinor, needsTopUp } from "@shop/core/orders";
import type { AdminOrderDetail } from "../api";

type DueOrder = Parameters<typeof codMinor>[0] &
  Parameters<typeof needsTopUp>[0] &
  Pick<AdminOrderDetail, "paid" | "exchangeOfId" | "paymentDueAt" | "amountDueMinor" | "balanceOnDelivery">;

/** Тот же набор условий, что у сервера (OrderMoney.topUpDueMinor): оплачен онлайн, стал дороже, ещё не отправлен. */
export function hasTopUp(order: DueOrder): boolean {
  return needsTopUp(order) && order.paid && !order.exchangeOfId && !!order.paymentDueAt;
}

/** Обязательную доплату онлайн на почте не берут — в «при получении» её нет; доплата «по желанию» там остаётся. */
export function moneyDue(order: DueOrder): { onlineMinor: number; onDeliveryMinor: number } {
  const onlineMinor = hasTopUp(order) && !order.balanceOnDelivery ? order.amountDueMinor : 0;
  return { onlineMinor, onDeliveryMinor: codMinor(order) - onlineMinor };
}
