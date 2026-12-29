"use client";

/** Вкладка «Деньги»: из чего сложились затраты, чего ещё не хватает и сколько стоит одна штука. */
import { Plus } from "lucide-react";
import { useState } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { money } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { COST_GAP, costOf, freightText, isBill, newCost, otherCosts, spentOf, type CostDraft } from "../../model/costs";
import { units } from "../../model/format";
import type { SupplyCostExpense, SupplyCostView } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useCosts } from "../../queries/result";
import { SumRow } from "../common/SumRow";
import { OrderSum } from "../review/MoneyPanel";
import { CostSheet } from "./CostSheet";
import { CostStepSheet, type CostStep } from "./CostStepSheet";
import { ExpenseRow } from "./ExpenseRow";
import { FreightSheet } from "./FreightSheet";

type Open = { draft: CostDraft } | { step: CostStep } | "freight" | null;

export function CostsPanel() {
  const { view } = useDesk();
  const costs = useCosts();
  const [open, setOpen] = useState<Open>(null);
  const close = () => setOpen(null);
  const c = costs.data;
  const changes = view.phase === "FIXED" || view.phase === "PARTIAL" || view.phase === "RECEIVED";
  return (
    <QueryState isLoading={costs.isLoading} isError={costs.isError && !c} error={costs.error} refetch={() => void costs.refetch()} loadingLabel="Считаем затраты">
      {c && (
        <div className="grid items-start gap-3 lg:grid-cols-2">
          <div className="flex flex-col gap-3">
            <Totals costs={c} onFreight={changes && !c.closed ? () => setOpen("freight") : null} />
            <Expenses costs={c} changes={changes} onOpen={setOpen} />
            {changes && <Closing costs={c} onStep={(step) => setOpen({ step })} />}
          </div>
          <div className="flex flex-col gap-3">
            <PerUnit costs={c} />
            {view.orders
              .filter((o) => o.money && (o.money.goodsMinor !== null || o.fields.TOTAL) && o.fields.UPLOAD !== "SKIP")
              .map((o) => (
                <OrderSum key={o.id} order={o} />
              ))}
          </div>
          {open === "freight" && <FreightSheet costs={c} onBill={() => setOpen({ draft: newCost("FREIGHT") })} onClose={close} />}
          {open !== null && open !== "freight" && "draft" in open && <CostSheet costs={c} start={open.draft} onClose={close} />}
          {open !== null && open !== "freight" && "step" in open && <CostStepSheet step={open.step} closed={c.closed} onClose={close} />}
        </div>
      )}
    </QueryState>
  );
}

function Totals({ costs: c, onFreight }: { costs: SupplyCostView; onFreight: (() => void) | null }) {
  const freight = freightText(c);
  const other = otherCosts(c);
  const billed = c.expenses.some(isBill);
  return (
    <section className="panel p-4">
      <h2 className="mb-1 text-[15px] font-semibold">Все затраты</h2>
      <dl>
        <SumRow label="Закупка">{money(c.purchaseMinor)}</SumRow>
        <SumRow label="Международная доставка">
          {onFreight && !billed ? (
            <button type="button" onClick={onFreight} className="focusable min-h-9 rounded-[var(--r-sm)] text-right underline decoration-dotted underline-offset-[5px] pointer-coarse:min-h-11">
              {freight.text}
            </button>
          ) : (
            freight.text
          )}
        </SumRow>
        {other !== 0 && <SumRow label="Другие расходы">{money(other)}</SumRow>}
        {c.unreturnedMinor > 0 && <SumRow label="Не вернули за то, что не приехало">{money(c.unreturnedMinor)}</SumRow>}
        <SumRow label={freight.waiting ? "Итого без доставки" : "Итого"} strong>
          {money(spentOf(c))}
        </SumRow>
        {c.lostMinor > 0 && <SumRow label="Из них брак">{money(c.lostMinor)}</SumRow>}
        {c.leftMinor !== 0 && <SumRow label="Не распределено по товарам">{money(c.leftMinor)}</SumRow>}
        {c.roundingMinor !== 0 && <SumRow label="Округление до копейки">{money(c.roundingMinor)}</SumRow>}
      </dl>
    </section>
  );
}

function Expenses({ costs: c, changes, onOpen }: { costs: SupplyCostView; changes: boolean; onOpen(open: Open): void }) {
  const edit = (e: SupplyCostExpense) => onOpen({ draft: costOf(e, c.rows) });
  return (
    <section className="panel p-4">
      <h2 className="text-[15px] font-semibold">Расходы и счета</h2>
      {c.expenses.length === 0 && <p className="mt-1 text-[13px] text-[var(--text-muted)]">Кроме закупки пока ничего не внесено.</p>}
      <ul className="mt-1 divide-y divide-[var(--line)]">
        {c.expenses.map((e) => (
          <ExpenseRow key={e.id} expense={e} closed={c.closed} onEdit={changes ? () => edit(e) : null} onRemove={changes && !e.charge ? () => onOpen({ step: { action: "REMOVE", expense: e } }) : null} />
        ))}
      </ul>
      {changes && (
        <div className="mt-3 flex flex-wrap gap-2">
          <Button variant="surface" className="min-h-11" icon={<Plus className="h-4 w-4" />} onClick={() => onOpen({ draft: newCost("FREIGHT") })}>
            Счёт за доставку
          </Button>
          <Button variant="ghost" className="min-h-11" onClick={() => onOpen({ draft: newCost("OTHER") })}>
            Другой расход
          </Button>
        </div>
      )}
    </section>
  );
}

function Closing({ costs: c, onStep }: { costs: SupplyCostView; onStep(step: CostStep): void }) {
  if (c.closed) {
    return (
      <section className="panel flex flex-wrap items-center justify-between gap-3 p-4 text-[13px]">
        <span>
          <b className="block text-[14px]">Все расходы учтены</b>
          <span className="text-[var(--text-muted)]">Прибыль по этой поставке окончательная.</span>
        </span>
        <Button variant="ghost" className="min-h-11" onClick={() => onStep({ action: "OPEN" })}>
          Открыть снова
        </Button>
      </section>
    );
  }
  return (
    <section className="panel p-4 text-[13px] leading-snug">
      <h2 className="text-[15px] font-semibold">Больше расходов не будет?</h2>
      {c.gaps.length === 0 ? (
        <>
          <p className="mt-1 text-[var(--text-muted)]">Тогда прибыль перестанет быть предварительной.</p>
          <Button variant="surface" className="mt-3 min-h-11" onClick={() => onStep({ action: "CLOSE" })}>
            Все расходы учтены
          </Button>
        </>
      ) : (
        <>
          <p className="mt-1 text-[var(--text-muted)]">Подтвердить это можно будет, когда решится:</p>
          <ul className="mt-2 list-disc pl-5">
            {c.gaps.map((g) => (
              <li key={g}>{COST_GAP[g]}</li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

function PerUnit({ costs: c }: { costs: SupplyCostView }) {
  return (
    <section className="panel p-4">
      <h2 className="text-[15px] font-semibold">Сколько стоит одна штука</h2>
      <p className="mb-1 text-[13px] text-[var(--text-muted)]">Закупка вместе с доставкой и другими расходами</p>
      <dl>
        {c.rows.map((r) => (
          <SumRow
            key={`${r.lineId}-${r.goods ?? ""}`}
            label={
              <>
                <span className="block break-words text-[var(--text)]">{r.title ?? "Без названия"}</span>
                <span className="block text-[12px]">{[r.variant, units(r.units)].filter(Boolean).join(" · ")}</span>
              </>
            }
          >
            {r.unitAfterMinor === null ? "—" : money(r.unitAfterMinor)}
          </SumRow>
        ))}
      </dl>
    </section>
  );
}
