"use client";

/** Как оплачена доставка до нас: счёт пришёл, придёт позже или платить не нужно. */
import { ChevronRight } from "lucide-react";
import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { useDesk } from "../../queries/desk";
import type { SupplyCostView } from "../../model/types";

interface Props {
  costs: SupplyCostView;
  onBill(): void;
  onClose(): void;
}

export function FreightSheet({ costs, onBill, onClose }: Props) {
  const desk = useDesk();
  const [due, setDue] = useState<string | null>(null);
  const { fields } = desk.view;
  const say = (state: "INCLUDED" | "FREE" | "WAITING", on?: string) => {
    if (costs.freight !== state) desk.edit("FREIGHT", "", state, fields.FREIGHT);
    if (on) desk.edit("FREIGHT_DUE", "", on, fields.FREIGHT_DUE);
    onClose();
  };
  return (
    <Modal open onClose={onClose} title="Международная доставка" size="dialog" backClose="supply-freight">
      {due === null ? (
        <div className="flex flex-col gap-2">
          <Way title="Пришёл счёт" note="Внесёте сумму, и она добавится к закупке каждой штуки" onClick={onBill} />
          <Way title="Счёт придёт позже" note="Товары можно продавать, прибыль пока будет предварительной" onClick={() => setDue(costs.freightDue ?? "")} />
          <Way title="Уже в сумме заказа" note="Отдельно платить не нужно" onClick={() => say("INCLUDED")} />
          <Way title="Бесплатная" note="Поставщик привёз за свой счёт" onClick={() => say("FREE")} />
        </div>
      ) : (
        <form
          className="flex flex-col gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            say("WAITING", due);
          }}
        >
          <Input label="Когда напомнить о счёте" type="date" className="text-[16px]" value={due} onChange={(e) => setDue(e.target.value)} />
          <Button type="submit" variant="accent" size="lg" className="min-h-[52px] w-full" disabled={due === ""}>
            Напомнить
          </Button>
        </form>
      )}
    </Modal>
  );
}

function Way({ title, note, onClick }: { title: string; note: string; onClick(): void }) {
  return (
    <button type="button" onClick={onClick} className="focusable flex min-h-[60px] w-full items-center justify-between gap-3 rounded-[var(--r-md)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-3 py-2 text-left hover:bg-[var(--surface-hover)]">
      <span className="min-w-0">
        <b className="block text-[14px] font-semibold">{title}</b>
        <span className="block text-[12px] leading-snug text-[var(--text-muted)]">{note}</span>
      </span>
      <ChevronRight className="h-4 w-4 shrink-0 text-[var(--text-muted)]" aria-hidden />
    </button>
  );
}
