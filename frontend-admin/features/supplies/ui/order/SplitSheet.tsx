"use client";

/** Одна строка заказа — разные товары или разные посылки: делим её штуки на части. Сумма частей всегда равна строке. */
import { Plus, X } from "lucide-react";
import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { QtyStepper } from "@shop/ui/primitives";
import { toast } from "@shop/ui/toast";
import { units } from "../../model/format";
import { goodsOf } from "../../model/goods";
import type { Pair } from "../../model/ledger";
import { partsOf } from "../../model/order";
import { useOrderActions } from "../../queries/order";
import { Thing } from "../common/Thing";

export function SplitSheet({ pair, onClose }: { pair: Pair; onClose(): void }) {
  const qty = pair.position.qty ?? 0;
  const [cut, setCut] = useState<readonly number[]>([1]);
  const { busy, split } = useOrderActions();
  const parts = partsOf(qty, cut);
  const rest = qty - cut.reduce((n, c) => n + c, 0);
  const set = (at: number, value: number) => setCut(cut.map((c, i) => (i === at ? value : c)));
  const go = async () => {
    if (!parts || !(await split(pair.position.id, parts))) return;
    toast.success("Строка разделена");
    onClose();
  };
  return (
    <Modal
      open
      onClose={onClose}
      title="Разделить строку"
      size="dialog"
      backClose="supply-split"
      footer={
        <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={!parts} loading={busy} onClick={() => void go()}>
          {parts ? `Разделить: ${parts.join(" + ")}` : "Разделить"}
        </Button>
      }
    >
      <div className="flex flex-col gap-4 text-[14px]">
        <Thing goods={goodsOf(pair)}>
          <span className="block">{units(qty)}</span>
        </Thing>
        <p className="leading-snug text-[var(--text-muted)]">У каждой части будет свой товар в магазине. Закупка за штуку не изменится.</p>
        <div className="panel flex flex-col gap-3 p-3">
          <div className="flex min-h-11 items-center justify-between gap-3">
            <span>Останется в строке</span>
            <b className="tabular">{units(rest)}</b>
          </div>
          {cut.map((c, i) => (
            <div key={i} className="flex items-center justify-between gap-3">
              <span>{cut.length > 1 ? `Часть ${i + 2}` : "Отделить"}</span>
              <span className="flex items-center gap-1">
                <QtyStepper min={1} max={c + Math.max(0, rest - 1)} value={c} onChange={(n) => set(i, n)} decreaseLabel={`Меньше в части ${i + 2}`} increaseLabel={`Больше в части ${i + 2}`} />
                {cut.length > 1 && (
                  <button type="button" aria-label={`Убрать часть ${i + 2}`} onClick={() => setCut(cut.filter((_, at) => at !== i))} className="focusable grid h-11 w-11 place-items-center rounded-[var(--r-md)] text-[var(--text-muted)] hover:text-[var(--text)]">
                    <X className="h-4 w-4" aria-hidden />
                  </button>
                )}
              </span>
            </div>
          ))}
          {rest > 1 && (
            <Button variant="ghost" className="min-h-11 self-start" icon={<Plus className="h-4 w-4" />} onClick={() => setCut([...cut, 1])}>
              Ещё часть
            </Button>
          )}
        </div>
      </div>
    </Modal>
  );
}
