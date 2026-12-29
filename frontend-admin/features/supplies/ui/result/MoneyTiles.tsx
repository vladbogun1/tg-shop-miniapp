"use client";

import { CircleCheck } from "lucide-react";
import { cn } from "@/lib/cn";
import { money } from "@shop/core/money";
import { freightText, profitNote, spentOf } from "../../model/costs";
import { useDesk } from "../../queries/desk";
import { useCosts, useSales } from "../../queries/result";

/** Четыре числа поставки; что из них ещё изменится, сказано под числом. */
export function MoneyTiles() {
  const { view } = useDesk();
  const costs = useCosts();
  const sales = useSales();
  const c = costs.data;
  if (!c || view.phase === "CANCELLED" || view.phase === "MERGED") return null;
  const freight = freightText(c);
  const s = sales.data;
  return (
    <>
      <dl className="mt-2.5 grid grid-cols-2 gap-2 lg:grid-cols-4">
        <Tile name="Закупка" value={c.gaps.includes("NO_PRICE") ? "Известна не вся" : money(c.purchaseMinor)} />
        <Tile name="Доставка" value={freight.text} warn={freight.waiting} />
        <Tile name="Потратили" value={money(spentOf(c))} note={freight.waiting ? "Без доставки" : "Закупка и расходы"} />
        <Tile name="Прибыль" value={s && s.sold > 0 && s.profitMinor !== null ? money(s.profitMinor) : "—"} note={s ? profitNote(s) : undefined} />
      </dl>
      {c.closed && view.phase === "RECEIVED" && view.nextAction === "NOTHING" && (
        <div role="status" className="mt-2.5 flex items-start gap-3 rounded-[var(--r-lg)] border border-[#2F5A41] bg-[#1A2A20] p-4 text-[13px] leading-snug">
          <CircleCheck className="h-5 w-5 shrink-0 text-[#54D98A]" aria-hidden />
          <div>
            <b className="block text-[14px]">Поставка завершена</b>
            <span className="text-[var(--text-muted)]">Все товары разобраны, все расходы учтены.</span>
          </div>
        </div>
      )}
    </>
  );
}

function Tile({ name, value, note, warn }: { name: string; value: string; note?: string; warn?: boolean }) {
  return (
    <div className="panel min-w-0 px-3 py-2.5">
      <dt className="text-[12px] text-[var(--text-muted)]">{name}</dt>
      <dd className={cn("tabular mt-0.5 break-words font-display text-[16px] font-bold leading-tight sm:text-[18px]", warn && "text-[#F6B84B]")}>{value}</dd>
      {note && <dd className="mt-0.5 text-[12px] leading-snug text-[var(--text-muted)]">{note}</dd>}
    </div>
  );
}
