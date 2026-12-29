"use client";

import { useConfirm } from "@shop/ui/confirm";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { units } from "../../model/format";
import { fitsWith } from "../../model/order";
import { useDesk } from "../../queries/desk";
import { useOrderActions } from "../../queries/order";
import { SupplyPick } from "../common/SupplyPick";

/** Две поставки едут вместе: выбранная входит в открытую. */
export function MergeSheet({ onClose }: { onClose(): void }) {
  const { view } = useDesk();
  const confirm = useConfirm();
  const { busy, merge } = useOrderActions();
  const draft = view.phase !== "FIXED";
  const join = async (other: string) => {
    const ok = await confirm({
      title: `Объединить №${other} с №${view.id}?`,
      message: `Все заказы и скрины №${other} перейдут в №${view.id}. Склад не изменится. Объединение можно отменить${draft ? ", пока заказ не зафиксирован" : ", пока ничего не пришло"}.`,
      confirmLabel: "Объединить",
    });
    if (!ok || !(await merge(other))) return;
    toast.success(`№${other} теперь в этой поставке`);
    onClose();
  };
  return (
    <Modal open onClose={onClose} title="Объединить поставки" size="dialog" backClose="supply-merge">
      <fieldset disabled={busy} aria-busy={busy} className="disabled:opacity-60">
        <SupplyPick
          question={`Какая поставка войдёт в №${view.id}?`}
          fits={(s) => fitsWith(view, s)}
          note={(s) => `${draft ? "черновик" : "едет"}, ${units(s.sums.units)}`}
          empty={draft ? "Других черновиков нет" : "Подходящих поставок нет: нужна такая, из которой ещё ничего не пришло"}
          onPick={(id) => void join(id)}
        />
      </fieldset>
    </Modal>
  );
}
