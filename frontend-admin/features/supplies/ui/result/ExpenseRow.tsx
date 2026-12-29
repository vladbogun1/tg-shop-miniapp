"use client";

import { FileText, Paperclip, Pencil, Trash2, X } from "lucide-react";
import { useRef } from "react";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { formatDate, formatShortDateTime } from "@shop/core/time";
import { money } from "@shop/core/money";
import { useConfirm } from "@shop/ui/confirm";
import { COST_KIND, COST_METHOD } from "../../model/costs";
import { amount, typedNumber } from "../../model/format";
import type { SupplyCostExpense, SupplyCostFile } from "../../model/types";
import { useCostActions } from "../../queries/result";

/** Что принимает сервер: снимок или PDF счёта. */
const PAPERS = "image/jpeg,image/png,image/webp,application/pdf";

interface Props {
  expense: SupplyCostExpense;
  closed: boolean;
  onEdit: (() => void) | null;
  onRemove: (() => void) | null;
}

/** Один расход: сколько, когда, как разделён и чем подтверждён. */
export function ExpenseRow({ expense: e, closed, onEdit, onRemove }: Props) {
  const input = useRef<HTMLInputElement>(null);
  const { addPaper } = useCostActions();
  const foreign = e.currency !== "UAH";
  return (
    <li className="py-2.5 text-[13px] leading-snug">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0 flex-1">
          <b className="block text-[14px] font-semibold">{COST_KIND[e.kind]}</b>
          <span className="block text-[var(--text-muted)]">
            {aboutOf(e)}
          </span>
          {e.note && <span className="block break-words">{e.note}</span>}
          {!e.charge && e.by && (
            <span className="block text-[12px] text-[var(--text-muted)]">
              {e.by} · {formatShortDateTime(e.at)}
            </span>
          )}
        </div>
        <span className="tabular shrink-0 text-right text-[14px] font-semibold">
          {e.uahMinor === null ? <span className="text-[#F6B84B]">Нужен курс</span> : money(e.uahMinor)}
          {foreign && <span className="block text-[12px] font-normal text-[var(--text-muted)]">{amount(e.amountMinor, e.currency)}</span>}
        </span>
        {onEdit && <Menu expense={e} onEdit={onEdit} onPaper={() => input.current?.click()} onRemove={onRemove} />}
      </div>
      {e.files.length > 0 && (
        <ul className="mt-1.5 flex flex-wrap gap-2">
          {e.files.map((f) => (
            <Paper key={f.id} expense={e} file={f} locked={closed || !onEdit} />
          ))}
        </ul>
      )}
      <input
        ref={input}
        type="file"
        accept={PAPERS}
        className="hidden"
        onChange={(event) => {
          const file = event.target.files?.[0];
          event.target.value = "";
          if (file) void addPaper(e, file);
        }}
      />
    </li>
  );
}

const aboutOf = (e: SupplyCostExpense) =>
  [e.charge && "Из заказа поставщика", e.spentOn && formatDate(e.spentOn), e.used && COST_METHOD[e.used].title, e.currency !== "UAH" && e.rate && `курс ${typedNumber(e.rate)}`].filter(Boolean).join(" · ");

function Menu({ expense: e, onEdit, onPaper, onRemove }: { expense: SupplyCostExpense; onEdit(): void; onPaper(): void; onRemove: (() => void) | null }) {
  const { busy } = useCostActions();
  const items: MenuItem[] = [
    { key: "edit", label: e.charge ? "Изменить распределение" : "Изменить", icon: <Pencil className="h-4 w-4" />, onSelect: onEdit },
    { key: "paper", label: "Приложить документ", icon: <Paperclip className="h-4 w-4" />, disabled: busy, onSelect: onPaper },
  ];
  if (onRemove) items.push({ key: "remove", label: "Удалить расход", icon: <Trash2 className="h-4 w-4" />, danger: true, onSelect: onRemove });
  return <ActionMenu title={COST_KIND[e.kind]} items={items} label="Действия с расходом" />;
}

function Paper({ expense, file, locked }: { expense: SupplyCostExpense; file: SupplyCostFile; locked: boolean }) {
  const { busy, openPaper, removePaper } = useCostActions();
  const confirm = useConfirm();
  const remove = async () => {
    if (await confirm({ title: "Удалить документ?", message: file.name, confirmLabel: "Удалить", danger: true })) await removePaper(expense, file);
  };
  return (
    <li className="flex min-w-0 max-w-full items-center rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)]">
      <button type="button" onClick={() => void openPaper(expense, file)} className="focusable flex min-h-9 min-w-0 items-center gap-1.5 rounded-[var(--r-md)] px-2.5 pointer-coarse:min-h-11">
        <FileText className="h-4 w-4 shrink-0 text-[var(--text-muted)]" aria-hidden />
        <span className="truncate">{file.name}</span>
      </button>
      {!locked && (
        <button type="button" disabled={busy} aria-label={`Удалить документ ${file.name}`} onClick={() => void remove()} className="focusable grid h-9 w-9 shrink-0 place-items-center text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:h-11 pointer-coarse:w-11">
          <X className="h-4 w-4" aria-hidden />
        </button>
      )}
    </li>
  );
}
