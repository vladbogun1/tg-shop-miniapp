"use client";

import { CalendarClock, Merge, PackageX, Pencil, Split, Undo2, Users } from "lucide-react";
import type { ReactNode } from "react";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { toast } from "@shop/ui/toast";
import { orderMoves, type OrderStep } from "../../model/order";
import { emptied } from "../../model/shipment";
import type { SupplyView } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useOrderActions } from "../../queries/order";
import type { OrderSheet } from "./OrderSheets";

const ICON: Record<OrderStep, ReactNode> = {
  TERM: <CalendarClock className="h-4 w-4" />,
  PREORDER: <Users className="h-4 w-4" />,
  MOVE: <Split className="h-4 w-4" />,
  MERGE: <Merge className="h-4 w-4" />,
  REOPEN: <Pencil className="h-4 w-4" />,
  CANCEL: <PackageX className="h-4 w-4" />,
};

/** Действия с заказом как пункты меню: недоступное серым, с причиной. */
export const orderItems = (view: SupplyView, onOpen: (sheet: OrderSheet) => void): MenuItem[] =>
  orderMoves(view).map(({ step, label, refused }) => ({
    key: step,
    label,
    icon: ICON[step],
    danger: step === "CANCEL",
    disabled: refused !== null,
    hint: refused ?? undefined,
    onSelect: () => onOpen({ step }),
  }));

/** Меню зафиксированной поставки. У отменённой действие одно — вернуть. */
export function OrderMenu({ onOpen }: { onOpen(sheet: OrderSheet): void }) {
  const { view } = useDesk();
  const { busy, restore } = useOrderActions();
  const confirm = useConfirm();
  if (view.phase === "CANCELLED") {
    if (!view.mayEdit || emptied(view)) return null;
    const back = async () => {
      const ok = await confirm({ title: "Вернуть поставку?", message: "Снова будем ждать этот товар. Остатки не изменятся. Покупатели, которых убрали из очереди, сами в неё не вернутся.", confirmLabel: "Вернуть" });
      if (ok && (await restore(null))) toast.success("Поставка возвращена");
    };
    return (
      <Button icon={<Undo2 className="h-4 w-4" />} loading={busy} onClick={() => void back()}>
        Вернуть поставку
      </Button>
    );
  }
  const items = orderItems(view, onOpen);
  return items.length > 0 ? <ActionMenu title={`Поставка №${view.id}`} items={items} trigger="header" label="Действия с поставкой" /> : null;
}
