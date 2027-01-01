import type { ComponentType } from "react";
import type { GoingBack } from "./inbox";

/** Props of the order drawer the inbox opens on top of itself. */
export interface OrderDrawerProps {
  orderId: string | null;
  initialTab?: "details" | "chat";
  initialAction?: "payment" | GoingBack;
  onClose: () => void;
}

/**
 * Что «Внимание» берёт у фичи «заказ»: карточка заказа и «Прочитать всё». Передаётся со страницы, а не
 * импортируется: цепочка заказ → товар → поддержка → «Внимание» иначе замкнулась бы в цикл.
 */
export interface InboxOrderSlot {
  OrderDrawer: ComponentType<OrderDrawerProps>;
  markAllRead: () => Promise<{ marked: number } | undefined>;
  /** Ключи кэша, которые устаревают после «Прочитать всё»: доска и личные отметки чатов. */
  staleAfterRead: (readonly unknown[])[];
}
