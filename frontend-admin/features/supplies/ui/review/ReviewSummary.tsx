"use client";

import { CircleCheck, TriangleAlert } from "lucide-react";
import { Toggle } from "@/components/ui/Toggle";
import { cn } from "@/lib/cn";
import { amount, positions, questions } from "../../model/format";
import { split } from "../../model/ledger";
import { summaryMoney } from "../../model/money";
import { useDesk } from "../../queries/desk";

const STATE = {
  ok: { text: "Сумма совпала до копейки", tone: "text-[#54D98A]", Icon: CircleCheck },
  differs: { text: "Сумма не сходится с оригиналом", tone: "text-[var(--danger-ink)]", Icon: TriangleAlert },
  missing: { text: "Итога на скринах нет, сверить не с чем", tone: "text-[#F6B84B]", Icon: TriangleAlert },
} as const;

/** Над ведомостью: сошлись ли деньги, сколько осталось и где сейчас товар. */
export function ReviewSummary() {
  const desk = useDesk();
  const { view, pairs } = desk;
  const total = view.finance ? summaryMoney(view) : null;
  const { todo, good } = split(pairs);
  const asks = view.questions.length;
  const state = total && STATE[total.state];
  const reading = view.phase === "READING";
  const left = reading ? "Сверим, когда всё прочитаем" : pairs.length === 0 ? "Добавьте товары или перечитайте скрины" : todo.length + asks === 0 ? "Все позиции проверены" : `Проверено: ${good.length} из ${good.length + todo.length}${asks > 0 ? ` · ${questions(asks)}` : ""}`;
  return (
    <section className="panel mb-3 flex flex-col gap-4 p-4 sm:flex-row sm:items-center sm:justify-between">
      <div className="flex flex-wrap items-center gap-x-6 gap-y-2">
        {total && (
          <div>
            <span className="field-label">К оплате</span>
            <div className="tabular font-display text-[25px] font-bold leading-tight">{amount(total.minor, total.currency)}</div>
          </div>
        )}
        <div className="min-w-0">
          {state ? (
            <div className={cn("flex items-center gap-1.5 text-[14px] font-semibold", state.tone)}>
              <state.Icon className="h-[18px] w-[18px] shrink-0" aria-hidden />
              {state.text}
            </div>
          ) : (
            <b className="text-[15px]">{positions(good.length + todo.length)}</b>
          )}
          <div className="mt-1 text-[13px] text-[var(--text-muted)]">{left}</div>
        </div>
      </div>
      <OnHand />
    </section>
  );
}

function OnHand() {
  const desk = useDesk();
  const on = desk.value("ON_HAND", "", desk.view.fields.ON_HAND) === "YES";
  return (
    <div className="flex min-h-11 flex-col justify-center">
      <Toggle checked={on} disabled={!desk.editable} onChange={(v) => desk.edit("ON_HAND", "", v ? "YES" : "", desk.view.fields.ON_HAND)} label="Товар уже у меня" />
      <span className="mt-1 text-[12px] text-[var(--text-muted)]">{on ? "После сверки сразу откроем пересчёт" : "После сверки будем ждать доставку"}</span>
    </div>
  );
}
