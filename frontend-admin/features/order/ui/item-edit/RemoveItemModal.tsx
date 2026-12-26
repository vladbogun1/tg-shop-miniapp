"use client";

/** «Убрать позицию»; если только что добавили другой товар — спрашиваем, не замена ли это. */
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { useState } from "react";
import { addedQuietly, likelyReplacement, totalAfter, type ChangeReason } from "../../model/item-history";
import { useRemoveOrderItem } from "../../queries/items";
import { canNotify, Chip, LeavingItem, NotifyToggle, ReasonChips, TotalShift, type ItemEditProps } from "./parts";

export function RemoveItemModal({ order, it, onClose, onDone }: ItemEditProps) {
  const candidate = likelyReplacement(order, it.id!);
  // Без ответа не убираем: от него зависит, что прочтёт покупатель.
  const [isSwap, setIsSwap] = useState<boolean>();
  const answered = !candidate || isSwap !== undefined;
  const [reason, setReason] = useState<ChangeReason>();
  const [notify, setNotify] = useState(() => !addedQuietly(order, it.id!));
  const remove = useRemoveOrderItem(order.id);

  function submit() {
    const body = {
      reason,
      notifyCustomer: notify && canNotify(order),
      replacedByItemId: isSwap ? (candidate?.id ?? undefined) : undefined,
    };
    remove.mutate({ itemId: it.id!, body }, { onSuccess: onDone });
  }

  return (
    <Modal
      open
      onClose={onClose}
      size="md"
      title="Убрать позицию"
      footer={
        <div className="flex w-full flex-wrap items-center justify-between gap-2">
          <NotifyToggle order={order} value={notify} onChange={setNotify} />
          <Button variant="danger" loading={remove.isPending} disabled={!answered} onClick={submit}>
            Убрать
          </Button>
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        <LeavingItem it={it} currency={order.currency} />
        {candidate && (
          <div>
            <p className="mb-2 text-[13.5px] text-[var(--text)]">Только что вы добавили «{candidate.title}». Это замена?</p>
            <div className="flex flex-wrap gap-2">
              <Chip active={isSwap === true} onClick={() => setIsSwap(true)}>
                Да, замена
              </Chip>
              <Chip active={isSwap === false} onClick={() => setIsSwap(false)}>
                Нет, просто убрать
              </Chip>
            </div>
          </div>
        )}
        <ReasonChips value={reason} onChange={setReason} />
        <div>
          <TotalShift order={order} after={totalAfter(order, it, 0)} />
          <p className="text-[12.5px] text-[var(--text-faint)]">Товар вернётся на склад.</p>
        </div>
      </div>
    </Modal>
  );
}
