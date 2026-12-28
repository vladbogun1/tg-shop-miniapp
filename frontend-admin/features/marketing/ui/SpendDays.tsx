"use client";

import { formatDayMonth } from "@shop/core/time";
import { useConfirm } from "@shop/ui/confirm";
import { Pencil, Trash2 } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { money } from "@/lib/money";
import type { AdSpendDay } from "../model/types";
import { useRemoveSpend } from "../queries";

export function SpendDays({ code, days, onEdit }: { code: string; days: AdSpendDay[]; onEdit: (date: string) => void }) {
  const confirm = useConfirm();
  const remove = useRemoveSpend(code);
  if (days.length === 0) return <p className="text-[13px] text-[var(--text-muted)]">За эти дни расход не внесён.</p>;

  async function ask(d: AdSpendDay) {
    const day = formatDayMonth(d.date);
    if (await confirm({ title: `Удалить расход за ${day}?`, message: `${money(d.amountMinor)} пропадёт из отчёта.`, confirmLabel: "Удалить", danger: true })) remove.mutate(d.date);
  }

  return (
    <ul className="flex min-w-0 flex-col gap-1.5">
      {[...days].sort((a, b) => (a.date < b.date ? 1 : -1)).map((d) => (
        <li key={d.date} className="card-2 flex min-w-0 items-center gap-2 px-3 py-1.5">
          <span className="min-w-0 flex-1 text-[13px] text-[var(--text-muted)]">{formatDayMonth(d.date)}</span>
          <span className="tabular text-right text-[13.5px] font-semibold text-[var(--ink)]">
            {money(d.amountMinor)}
            {d.currency === "USD" && <span className="block text-[11.5px] font-normal text-[var(--text-faint)]">{money(d.inputMinor, "USD")} по {d.fxRate}</span>}
          </span>
          <Button size="icon" variant="ghost" aria-label={`Изменить расход за ${formatDayMonth(d.date)}`} icon={<Pencil className="h-4 w-4" />} onClick={() => onEdit(d.date)} />
          <Button size="icon" variant="ghost" aria-label={`Удалить расход за ${formatDayMonth(d.date)}`} icon={<Trash2 className="h-4 w-4" />} disabled={remove.isPending} onClick={() => void ask(d)} />
        </li>
      ))}
    </ul>
  );
}
