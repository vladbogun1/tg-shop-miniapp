"use client";

/** Счёт за доставку или другой расход: сумма → как разделить → что изменится → записать. */
import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";
import { Textarea } from "@/components/ui/Textarea";
import { Toggle } from "@/components/ui/Toggle";
import { cn } from "@/lib/cn";
import { useDebounced } from "@/lib/use-debounced";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { COST_KIND, COST_METHOD, costCommand, costLines, knownWeights, termsOf, type CostConsent, type CostDraft, type CostKind, type CostLine, type CostMethod } from "../../model/costs";
import type { SupplyCostView } from "../../model/types";
import { useCostActions, useCostPreview } from "../../queries/result";
import { CostImpact } from "./CostImpact";

const CURRENCIES = [
  { value: "UAH", label: "₴ гривна" },
  { value: "USD", label: "$ доллар" },
  { value: "EUR", label: "€ евро" },
  { value: "CNY", label: "¥ юань" },
  { value: "PLN", label: "zł злотый" },
];
const KINDS = (Object.keys(COST_KIND) as CostKind[]).map((value) => ({ value, label: COST_KIND[value] }));
const METHODS: readonly CostMethod[] = ["BY_QTY", "BY_VALUE", "BY_WEIGHT", "MANUAL"];
const NOTE_MAX = 500;
const TYPING_MS = 350;

/** Введённое, расчёт сервера по нему и запись. */
function useCostDraft(costs: SupplyCostView, start: CostDraft, onDone: () => void) {
  const [draft, setDraft] = useState(start);
  const [consent, setConsent] = useState({ again: false, belowZero: false, reason: "" });
  const [sent, setSent] = useState(false);
  const { busy, apply } = useCostActions();
  const lines = costLines(costs.rows, draft.lineIds);
  const typed = termsOf(draft, lines);
  // Причина нужна только при записи: от неё расчёт не меняется.
  const wanted = "terms" in typed ? costCommand(draft, typed.terms, { ...consent, reason: "" }) : null;
  const key = JSON.stringify(wanted);
  const settled = useDebounced(key, TYPING_MS);
  const preview = useCostPreview(settled === key ? wanted : null, sent);
  const fresh = settled === key && !preview.isFetching && !preview.isPlaceholderData;
  const token = fresh && wanted !== null ? (preview.data?.token ?? null) : null;

  const save = async () => {
    if (!("terms" in typed) || token === null) return;
    setSent(true);
    if (await apply(costCommand(draft, typed.terms, consent), token)) {
      toast.success(draft.kind === "FREIGHT" ? "Доставка учтена" : "Расход записан");
      onDone();
    } else setSent(false);
  };
  return {
    draft,
    say: (change: Partial<CostDraft>) => setDraft({ ...draft, ...change }),
    consent,
    agree: (change: Partial<CostConsent>) => setConsent({ ...consent, ...change }),
    lines,
    missing: "missing" in typed ? typed.missing : null,
    preview,
    fresh,
    ready: token !== null && !(costs.closed && consent.reason.trim() === ""),
    dirty: JSON.stringify(draft) !== JSON.stringify(start),
    busy,
    save,
  };
}

export function CostSheet({ costs, start, onClose }: { costs: SupplyCostView; start: CostDraft; onClose(): void }) {
  const form = useCostDraft(costs, start, onClose);
  const { draft, say, consent, agree } = form;
  const freight = start.kind === "FREIGHT";
  return (
    <Modal
      open
      onClose={onClose}
      title={titleOf(start)}
      size="dialog"
      backClose="supply-cost"
      dirty={form.dirty}
      footer={
        <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={!form.ready} loading={form.busy} onClick={() => void form.save()}>
          {saveText(start)}
        </Button>
      }
    >
      <div className="flex flex-col gap-4 text-[14px]">
        {start.charge ? <p className="text-[13px] text-[var(--text-muted)]">Эта сумма напечатана в заказе поставщика. Здесь меняется только то, как она ложится на товары.</p> : <Sum draft={draft} pickKind={!freight} onChange={say} />}
        <Methods value={draft.method} onChange={(method) => say({ method, parts: method === "BY_WEIGHT" ? knownWeights(costs.rows) : {} })} />
        {(draft.method === "BY_WEIGHT" || draft.method === "MANUAL") && <Parts draft={draft} lines={form.lines} onChange={(parts) => say({ parts })} />}
        {costs.closed && <Textarea label="Почему меняем закрытые расходы" rows={2} maxLength={NOTE_MAX} className="text-[16px]" value={consent.reason} onChange={(e) => agree({ reason: e.target.value })} />}
        {form.missing !== null ? (
          <p role="status" className="text-[13px] text-[var(--text-muted)]">
            {form.missing}
          </p>
        ) : (
          <Outcome form={form} />
        )}
        {!start.charge && <Extra draft={draft} open={start.spentOn !== "" || start.note !== ""} onChange={say} />}
      </div>
    </Modal>
  );
}

/** Что изменится и на что сервер просит отдельного согласия. */
function Outcome({ form }: { form: ReturnType<typeof useCostDraft> }) {
  const { preview, consent, agree } = form;
  return (
    <>
      <CostImpact preview={preview.data} error={preview.error} stale={!form.fresh} onRetry={() => void preview.refetch()} />
      {preview.data?.duplicate && <Toggle checked={consent.again} onChange={(again) => agree({ again })} label="Такой расход уже есть. Это ещё один платёж" />}
      {preview.data?.belowZero && <Toggle checked={consent.belowZero} onChange={(belowZero) => agree({ belowZero })} label="Часть товаров будет стоить меньше нуля. Так и должно быть" />}
    </>
  );
}

function saveText(start: CostDraft): string {
  if (start.id !== null) return "Сохранить изменения";
  return start.kind === "FREIGHT" ? "Учесть доставку" : "Записать расход";
}

function titleOf(d: CostDraft): string {
  if (d.charge) return "Как распределить расход";
  if (d.kind === "FREIGHT") return "Международная доставка";
  return d.id === null ? "Новый расход" : COST_KIND[d.kind];
}

function Sum({ draft, pickKind, onChange }: { draft: CostDraft; pickKind: boolean; onChange(change: Partial<CostDraft>): void }) {
  const foreign = draft.currency !== "UAH";
  return (
    <>
      {pickKind && <Select label="Что это" value={draft.kind} options={KINDS} onChange={(kind) => onChange({ kind })} />}
      <div className="grid grid-cols-[minmax(0,1fr)_minmax(0,132px)] gap-2">
        <Input label={pickKind ? "Сумма" : "Сумма счёта"} inputMode="decimal" className="text-[16px]" value={draft.amount} onChange={(e) => onChange({ amount: e.target.value })} data-autofocus />
        <Select label="Валюта" value={draft.currency} options={CURRENCIES} onChange={(currency) => onChange({ currency, rate: "" })} />
      </div>
      {foreign && <Input label="Курс, ₴ за единицу" inputMode="decimal" className="text-[16px]" value={draft.rate} onChange={(e) => onChange({ rate: e.target.value })} />}
      {pickKind && <Toggle checked={draft.back} onChange={(back) => onChange({ back })} label="Это возврат денег: сумма вычтется" />}
      {draft.back && <Note label="За что вернули" draft={draft} onChange={onChange} />}
    </>
  );
}

const Note = ({ label, draft, onChange }: { label: string; draft: CostDraft; onChange(change: Partial<CostDraft>): void }) => (
  <Textarea label={label} rows={2} maxLength={NOTE_MAX} className="text-[16px]" value={draft.note} onChange={(e) => onChange({ note: e.target.value })} />
);

/** Необязательное — под расчётом и свёрнуто, чтобы расчёт был виден сразу после выбора способа. */
function Extra({ draft, open, onChange }: { draft: CostDraft; open: boolean; onChange(change: Partial<CostDraft>): void }) {
  return (
    <details open={open} className="border-t border-[var(--line)]">
      <summary className="focusable flex min-h-11 cursor-pointer items-center text-[13px] text-[var(--text-muted)]">Дата оплаты и комментарий</summary>
      <div className="flex flex-col gap-4 pt-1">
        <Input label="Дата оплаты" type="date" className="text-[16px]" value={draft.spentOn} onChange={(e) => onChange({ spentOn: e.target.value })} />
        {!draft.back && <Note label="Комментарий" draft={draft} onChange={onChange} />}
      </div>
    </details>
  );
}

function Methods({ value, onChange }: { value: CostMethod | null; onChange(method: CostMethod): void }) {
  return (
    <fieldset>
      <legend className="field-label mb-1.5">Как распределить расходы?</legend>
      <div className="flex flex-col gap-2">
        {METHODS.map((m) => (
          <label
            key={m}
            className={cn(
              "flex min-h-[52px] cursor-pointer items-center gap-3 rounded-[var(--r-md)] border px-3 py-2",
              value === m ? "border-[var(--accent)] bg-[var(--accent-soft)]" : "border-[var(--line-strong)] bg-[var(--surface-2)] hover:bg-[var(--surface-hover)]",
            )}
          >
            <input type="radio" name="cost-method" checked={value === m} onChange={() => onChange(m)} className="h-5 w-5 shrink-0 accent-[var(--accent)]" />
            <span className="min-w-0">
              <b className="block font-semibold">{COST_METHOD[m].title}</b>
              <span className="block text-[12px] text-[var(--text-muted)]">{COST_METHOD[m].note}</span>
            </span>
          </label>
        ))}
      </div>
    </fieldset>
  );
}

function Parts({ draft, lines, onChange }: { draft: CostDraft; lines: readonly CostLine[]; onChange(parts: Record<string, string>): void }) {
  const weight = draft.method === "BY_WEIGHT";
  return (
    <ul className="panel divide-y divide-[var(--line)] px-3">
      {lines.map((l) => (
        <li key={l.lineId} className="flex items-center justify-between gap-3 py-2">
          <span className="min-w-0 break-words text-[13px] leading-snug">
            {l.title}
            <span className="block text-[12px] text-[var(--text-muted)]">{l.units} шт.</span>
          </span>
          <Input
            aria-label={weight ? `Вес одной штуки: ${l.title}` : `Сумма: ${l.title}`}
            inputMode={weight ? "numeric" : "decimal"}
            className="w-28 text-right text-[16px]"
            placeholder={weight ? "граммы" : "0"}
            value={draft.parts[l.lineId] ?? ""}
            onChange={(e) => onChange({ ...draft.parts, [l.lineId]: e.target.value })}
          />
        </li>
      ))}
    </ul>
  );
}
