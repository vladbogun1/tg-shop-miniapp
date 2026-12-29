"use client";

/** Удалить расход, закрыть расходы, открыть их снова: одно подтверждение с расчётом. */
import { useState } from "react";
import { Textarea } from "@/components/ui/Textarea";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { COST_GAP, COST_KIND } from "../../model/costs";
import { amount } from "../../model/format";
import type { SupplyCostCommand, SupplyCostExpense, SupplyCostPreview } from "../../model/types";
import { useCostActions, useCostPreview } from "../../queries/result";
import { CostImpact } from "./CostImpact";

export type CostStep = { action: "REMOVE"; expense: SupplyCostExpense } | { action: "CLOSE" } | { action: "OPEN" };

const TEXT = {
  REMOVE: { title: "Удалить расход?", action: "Удалить", done: "Расход удалён" },
  CLOSE: { title: "Все расходы учтены?", action: "Да, все учтены", done: "Расходы закрыты" },
  OPEN: { title: "Открыть расходы снова?", action: "Открыть", done: "Расходы снова открыты" },
} as const;

const REASON_MAX = 500;

function useCostStep(step: CostStep, closed: boolean, onDone: () => void) {
  const [reason, setReason] = useState("");
  const [belowZero, setBelowZero] = useState(false);
  const [sent, setSent] = useState(false);
  const { busy, apply } = useCostActions();
  const command: SupplyCostCommand = { action: step.action, expenseId: step.action === "REMOVE" ? step.expense.id : undefined, belowZero };
  const preview = useCostPreview(command, sent);
  const token = preview.isFetching ? null : (preview.data?.token ?? null);
  const save = async () => {
    setSent(true);
    if (await apply({ ...command, reason: reason.trim() || undefined }, token)) {
      toast.success(TEXT[step.action].done);
      onDone();
    } else setSent(false);
  };
  return { reason, setReason, belowZero, setBelowZero, busy, preview, save, ready: token !== null && !(closed && reason.trim() === "") };
}

export function CostStepSheet({ step, closed, onClose }: { step: CostStep; closed: boolean; onClose(): void }) {
  const form = useCostStep(step, closed, onClose);
  const { preview } = form;
  const text = TEXT[step.action];
  return (
    <Modal
      open
      onClose={onClose}
      title={text.title}
      size="dialog"
      backClose="supply-cost-step"
      footer={
        <Button variant={step.action === "REMOVE" ? "danger" : "accent"} size="lg" className="min-h-[52px] w-full" disabled={!form.ready} loading={form.busy} onClick={() => void form.save()}>
          {text.action}
        </Button>
      }
    >
      <div className="flex flex-col gap-3 text-[14px] leading-snug">
        <p className="text-[var(--text-muted)]">{about(step)}</p>
        {closed && <Textarea label="Причина" rows={2} maxLength={REASON_MAX} className="text-[16px]" value={form.reason} onChange={(e) => form.setReason(e.target.value)} />}
        {step.action === "CLOSE" && preview.data && <Gaps gaps={preview.data.gaps} />}
        {preview.data?.belowZero && !form.belowZero && (
          <Button variant="outline" onClick={() => form.setBelowZero(true)}>
            Часть товаров будет стоить меньше нуля. Всё верно
          </Button>
        )}
        {(step.action === "REMOVE" || preview.isError) && <CostImpact preview={preview.data} error={preview.error} stale={preview.isFetching} onRetry={() => void preview.refetch()} />}
      </div>
    </Modal>
  );
}

function Gaps({ gaps }: { gaps: SupplyCostPreview["gaps"] }) {
  if (gaps.length === 0) return null;
  return (
    <ul className="list-disc pl-5 text-[#F6B84B]">
      {gaps.map((g) => (
        <li key={g}>{COST_GAP[g]}</li>
      ))}
    </ul>
  );
}

function about(step: CostStep): string {
  if (step.action === "REMOVE") return `${COST_KIND[step.expense.kind]} · ${amount(step.expense.amountMinor, step.expense.currency)}. Закупка и прибыль пересчитаются, в истории останется запись.`;
  if (step.action === "CLOSE") return "Прибыль перестанет быть предварительной. Если придёт ещё один счёт, расходы можно открыть снова.";
  return "Прибыль снова станет предварительной, пока вы не подтвердите, что учтено всё.";
}
