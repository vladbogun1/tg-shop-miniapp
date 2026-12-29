/** Как магазин достучится до покупателя: бот, письмо (заказ без входа) или никак (заказ админа без Telegram id). */
import type { AdminOrderDetail } from "../api";

export type Reach = "telegram" | "mail" | "none";

type ReachOrder = { tgUserId?: number | null; admin?: Pick<NonNullable<AdminOrderDetail["admin"]>, "guest"> | null };

export function reachOf(order: ReachOrder): Reach {
  if (order.admin?.guest) return "mail";
  return (order.tgUserId ?? 0) > 0 ? "telegram" : "none";
}

/** Подпись переключателя «сообщить». */
export const NOTIFY_LABEL: Record<Reach, string> = {
  telegram: "Сообщить покупателю в Telegram",
  mail: "Сообщить покупателю письмом",
  none: "Сообщить нельзя: нет Telegram",
};
