import type { AdminOrderDetail } from "../../api";
import type { DrawerRules } from "../../model/drawer-rules";
import type { DetailHandlers } from "../details/types";
import type { ItemEditMode, ModalName } from "./use-drawer-modals";
import type { useOrderActions } from "./use-order-actions";

/** Что «Детали» могут делать с заказом: каждая кнопка открывает окно или запускает действие; недоступные — undefined. */
export function buildDetailHandlers(args: {
  order: AdminOrderDetail | undefined;
  rules: DrawerRules;
  canMerge: boolean;
  busyKey: string | null;
  actions: ReturnType<typeof useOrderActions>;
  show: (name: ModalName) => void;
  editItem: (mode: ItemEditMode, itemId: number) => void;
  openOrder: (id: string) => void;
  openCustomer: () => void;
  openProduct: (id: string) => void;
  onPaymentChanged: () => void;
}): DetailHandlers {
  const { order, rules, canMerge, actions, show, editItem } = args;
  return {
    busyKey: args.busyKey,
    onChangeQty: actions.changeQty,
    onRemoveItem: (id) => editItem("remove", id),
    onReplaceItem: (id) => editItem("replace", id),
    onAddItem: () => show("gift"),
    // Открыть кейс негде: гость не входит в кабинет.
    onGiftCase: order?.admin?.guest ? undefined : () => show("case"),
    onRemoveCase: () => void actions.removeCase(order?.gift?.promo?.code),
    onDiscount: () => show("discount"),
    onEditDelivery: () => show("delivery"),
    onEditTracking: () => show("tracking"),
    onOpenCustomer: order?.tgUserId ? args.openCustomer : undefined,
    onReturn: rules.canReturn ? () => show("return") : undefined,
    onReturnReceived: rules.inTransit ? () => show("received") : undefined,
    onUnarchive: rules.canUnarchive ? () => void actions.applyUnarchive() : undefined,
    onExchange: rules.canExchange ? () => show("exchange") : undefined,
    onMerge: canMerge ? () => show("merge") : undefined,
    onOpenOrder: args.openOrder,
    onOpenProduct: args.openProduct,
    onPaymentChanged: args.onPaymentChanged,
  };
}
