"use client";

import type { AdminOrderDetail } from "../../api";
import type { ItemEdit } from "../drawer/use-drawer-modals";
import { RemoveItemModal } from "./RemoveItemModal";
import { ReplaceItemModal } from "./ReplaceItemModal";

/** Окно над одной позицией заказа; позиции уже нет (убрали в другой вкладке) — окна тоже нет. */
export function ItemEditModal({
  order,
  edit,
  onClose,
  onChanged,
}: {
  order: AdminOrderDetail | undefined;
  edit: ItemEdit | null;
  onClose: () => void;
  onChanged: () => void;
}) {
  const it = edit && order?.items.find((x) => x.id === edit.itemId);
  if (!order || !it) return null;
  const View = edit.mode === "replace" ? ReplaceItemModal : RemoveItemModal;
  return (
    <View
      key={edit.itemId}
      order={order}
      it={it}
      onClose={onClose}
      onDone={() => {
        onChanged();
        onClose();
      }}
    />
  );
}
