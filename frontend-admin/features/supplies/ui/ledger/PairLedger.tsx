"use client";

import { ChevronDown, ChevronRight, CircleCheck } from "lucide-react";
import { useState } from "react";
import { split, type Pair } from "../../model/ledger";
import type { PairActions } from "./pair-actions";
import { PairRow } from "./PairRow";

/** Ведомость: сверху то, что ждёт человека, проверенное свёрнуто — его уже не нужно читать. */
export function PairLedger({ pairs, actions, onlyTodo, fixed }: { pairs: readonly Pair[]; actions: PairActions; onlyTodo?: boolean; fixed?: boolean }) {
  const { todo, good, off } = split(pairs);
  // Заказ зафиксирован — сверять больше нечего, все позиции просто на виду.
  const open = fixed ? pairs.filter((p) => p.state !== "off") : todo;
  return (
    <div className="flex flex-col gap-2.5">
      <div className="grid grid-cols-2 gap-6 px-2.5 text-[12px] font-semibold text-[var(--text-muted)] md:gap-12 md:px-4">
        <span>{fixed ? "Заказ поставщику" : "У поставщика"}</span>
        <span>В магазине</span>
      </div>
      {open.map((p) => (
        <PairRow key={p.position.id} pair={p} actions={actions} />
      ))}
      {!onlyTodo && !fixed && <Folded title="Проверенные позиции" pairs={good} actions={actions} open={todo.length === 0} good />}
      {!onlyTodo && <Folded title="Не входят в заказ" pairs={off} actions={actions} open={false} />}
    </div>
  );
}

function Folded({ title, pairs, actions, open, good }: { title: string; pairs: readonly Pair[]; actions: PairActions; open: boolean; good?: boolean }) {
  // Пока человек сам не нажал, раскрытием управляет ход сверки: решено всё — видно всё.
  const [chosen, setChosen] = useState<boolean | null>(null);
  if (pairs.length === 0) return null;
  const shown = chosen ?? open;
  const Arrow = shown ? ChevronDown : ChevronRight;
  return (
    <>
      <button
        type="button"
        aria-expanded={shown}
        onClick={() => setChosen(!shown)}
        className="focusable flex min-h-12 w-full items-center justify-between gap-3 rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface)] px-4 py-3 text-left text-[14px] font-medium"
      >
        <span className="flex items-center gap-2">
          {good && <CircleCheck className="h-[18px] w-[18px] text-[var(--ok)]" aria-hidden />}
          {title} · {pairs.length}
        </span>
        <Arrow className="h-4 w-4 text-[var(--text-muted)]" aria-hidden />
      </button>
      {shown && pairs.map((p) => <PairRow key={p.position.id} pair={p} actions={actions} />)}
    </>
  );
}
