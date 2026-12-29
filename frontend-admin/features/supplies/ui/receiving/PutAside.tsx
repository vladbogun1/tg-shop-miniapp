"use client";

import { ChevronRight, CircleAlert } from "lucide-react";
import { useState } from "react";
import { units } from "../../model/format";
import { asideKind } from "../../model/shipment";
import type { SupplyBoxHead } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useBoxResult } from "../../queries/receiving";
import { IssueSheet } from "./IssueSheet";

/** Вещи принятой коробки, о которых ещё не решили. */
export function PutAside({ box }: { box: SupplyBoxHead }) {
  const { view } = useDesk();
  const result = useBoxResult(box.id);
  const [open, setOpen] = useState<number | null>(null);
  // У спорного пересчёта остаток появляется только после ответа, сколько их.
  const items = (result.data?.putAside ?? []).filter((x) => !x.counted || x.left + x.leftDamaged > 0);
  const asked = items.find((x) => x.id === open);
  return (
    <section data-aside className="mt-2.5 scroll-mt-20 rounded-[var(--r-lg)] border border-[#77542A] bg-[#2A211A] p-4 text-[13px] leading-snug">
      <div className="flex items-start gap-2">
        <CircleAlert className="mt-0.5 h-4 w-4 shrink-0 text-[#F6B84B]" aria-hidden />
        <div className="min-w-0 flex-1">
          <b className="block text-[14px]">
            Отложено {units(box.putAside)} · коробка №{box.no}
          </b>
          <p className="mt-1 text-[#D9B98A]">Эти вещи недоступны для продажи. Остальные товары можно принимать дальше.</p>
        </div>
      </div>
      <ul className="mt-3 flex flex-col gap-2">
        {items.map((x) => (
          <li key={x.id}>
            <button type="button" disabled={view.deleted} onClick={() => setOpen(x.id)} className="focusable flex min-h-12 w-full items-center justify-between gap-3 rounded-[var(--r-md)] border border-[#77542A] bg-[#33281E] px-3 py-2 text-left hover:bg-[#3D3024]">
              <span className="min-w-0 break-words">
                <b className="block text-[14px] font-semibold">{[x.title ?? "Товар удалён из каталога", x.variant].filter(Boolean).join(" · ")}</b>
                <span className="text-[#D9B98A]">{x.counted ? `${units(x.left + x.leftDamaged)} · ${asideKind(x)}` : `Насчитали ${x.qty} и ${x.again ?? "—"}`}</span>
              </span>
              <span className="inline-flex shrink-0 items-center gap-1 font-semibold">
                Разобрать
                <ChevronRight className="h-4 w-4" aria-hidden />
              </span>
            </button>
          </li>
        ))}
      </ul>
      {asked && <IssueSheet key={asked.id} box={box} item={asked} onClose={() => setOpen(null)} />}
    </section>
  );
}
