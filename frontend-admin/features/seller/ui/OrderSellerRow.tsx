"use client";

/** Строка «ФОП» в карточке заказа: чей заказ и, пока он не отправлен, передача другому. С одним ФОПом строки нет. */
import { useState } from "react";
import { Scale } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { Select } from "@/components/ui/Select";
import { useChangeOrderSeller, useSellerOptions } from "../queries";
import type { SellerOption } from "../model/types";

interface Props {
  orderId: string;
  sellerId: string;
  sellerName: string;
  /** Заказ ещё не отправлен: ФОП можно сменить. */
  editable: boolean;
  onChanged: () => void;
}

export function OrderSellerRow({ orderId, sellerId, sellerName, editable, onChanged }: Props) {
  const all = useSellerOptions().data ?? [];
  const [open, setOpen] = useState(false);
  const others = all.filter((s) => s.id !== sellerId);
  if (others.length === 0) return null;
  return (
    <div className="flex min-w-0 items-center gap-2 text-[14px] text-[var(--text)]">
      <Scale className="h-4 w-4 shrink-0 text-[var(--text-muted)]" />
      <span className="min-w-0 break-words">
        ФОП: <b className="font-semibold">{sellerName}</b>
      </span>
      {editable && (
        <button type="button" onClick={() => setOpen(true)} className="hit ml-auto shrink-0 text-[12.5px] font-semibold text-[var(--accent-hi)] hover:underline">
          Сменить
        </button>
      )}
      {open && <ChangeModal orderId={orderId} from={sellerName} others={others} onClose={() => setOpen(false)} onChanged={onChanged} />}
    </div>
  );
}

function ChangeModal({ orderId, from, others, onClose, onChanged }: { orderId: string; from: string; others: SellerOption[]; onClose: () => void; onChanged: () => void }) {
  const [to, setTo] = useState(others[0].id);
  const change = useChangeOrderSeller(orderId, () => {
    onChanged();
    onClose();
  });
  return (
    <Modal
      open
      onClose={onClose}
      size="sm"
      title="Передать заказ другому ФОПу"
      closeOnBackdrop={!change.isPending}
      footer={
        <>
          <ModalCancel disabled={change.isPending} />
          <Button variant="accent" loading={change.isPending} onClick={() => change.mutate(to)}>
            Передать
          </Button>
        </>
      }
    >
      <div className="flex min-w-0 flex-col gap-3 text-[14px] leading-relaxed text-[var(--text-muted)]">
        <Select label="Кому" value={to} options={others.map((s) => ({ value: s.id, label: s.name }))} onChange={setTo} />
        <p>ТТН, наложка, счёт на оплату и чек этого заказа пойдут от нового ФОПа. Сейчас заказ за «{from}».</p>
      </div>
    </Modal>
  );
}
