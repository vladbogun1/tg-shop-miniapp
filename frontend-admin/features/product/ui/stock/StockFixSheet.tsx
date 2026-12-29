"use client";

/**
 * «Исправить остаток» — одна шторка для списка и карточки товара. Человек говорит, что произошло и сколько штук;
 * заранее не выбрано ничего. Меняет остаток сразу, отдельно от сохранения карточки.
 * 409 STOCK_CONFLICT (остаток сдвинулся) — показать новое число и спросить заново, сами не повторяем.
 */
import { ArrowRight, Check, Truck } from "lucide-react";
import Link from "next/link";
import { useState, type ReactNode } from "react";
import { ApiError, errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { Textarea } from "@/components/ui/Textarea";
import { cn } from "@/lib/cn";
import {
  adds,
  EMPTY_FIX,
  FIX_OPTIONS,
  fixBody,
  fixedText,
  fixProblem,
  NOTE_MAX,
  pickedRow,
  shelfRows,
  stockAfter,
  UNITS_MAX,
  type FixDraft,
  type ShelfRow,
} from "../../model/shelf-fix";
import type { AdminProduct } from "../../model/types";
import { isDoubleSubmit, useFixStock, useProductsByIds } from "../../queries";

const QUICK_UNITS = [1, 2, 3];
/** Полка уже другая: показать новое число и спросить количество заново. */
const MOVED = new Set(["STOCK_CONFLICT", "OUT_OF_STOCK", "UNITS_HELD"]);

const tile = (on: boolean) =>
  cn(
    "focusable rounded-[var(--r-md)] border bg-[var(--surface-2)] hover:bg-[var(--surface-hover)] disabled:pointer-events-none disabled:opacity-40",
    on ? "border-[var(--accent)]" : "border-[var(--line-strong)]"
  );

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div role="group" aria-label={title} className="flex flex-col gap-2">
      <b className="text-[14px]">{title}</b>
      {children}
    </div>
  );
}

function Rows({ rows, picked, onPick }: { rows: readonly ShelfRow[]; picked: ShelfRow | null; onPick(row: ShelfRow): void }) {
  return (
    <Section title="Какой вариант?">
      {rows.map((r) => (
        <button key={r.variantId ?? r.name} type="button" aria-pressed={picked === r} onClick={() => onPick(r)} className={cn(tile(picked === r), "flex min-h-11 items-center justify-between gap-3 px-3 py-2 text-left text-[14px]")}>
          <span className="min-w-0 break-words">{r.name}</span>
          <span className="tabular shrink-0 text-[var(--text-muted)]">{r.stock} шт</span>
        </button>
      ))}
    </Section>
  );
}

function What({ draft, empty, onPick }: { draft: FixDraft; empty: boolean; onPick(what: FixDraft["what"]): void }) {
  return (
    <Section title="Что произошло?">
      <div className="grid grid-cols-2 gap-2">
        {FIX_OPTIONS.map((o) => {
          const on = draft.what === o.value;
          return (
            <button key={o.value} type="button" aria-pressed={on} disabled={empty && !adds(o.value)} onClick={() => onPick(o.value)} className={cn(tile(on), "flex min-h-[56px] items-center justify-between gap-2 px-3 py-2 text-left")}>
              <span className="min-w-0">
                <b className="block text-[14px] font-semibold leading-snug">{o.title}</b>
                <span className="hidden text-[12.5px] leading-snug text-[var(--text-muted)] sm:block">{o.note}</span>
              </span>
              <Check aria-hidden className={cn("h-4 w-4 shrink-0 text-[var(--accent-hi)]", !on && "invisible")} />
            </button>
          );
        })}
      </div>
    </Section>
  );
}

function Units({ units, onChange }: { units: number | null; onChange(n: number | null): void }) {
  // Набранное руками показывает поле; нажатая кнопка поле очищает.
  const [typed, setTyped] = useState("");
  const type = (raw: string) => {
    const digits = raw.replace(/\D/g, "").slice(0, 4);
    setTyped(digits);
    onChange(digits ? Math.min(UNITS_MAX, Number(digits)) : null);
  };
  return (
    <Section title="Сколько штук?">
      <div className="grid grid-cols-[repeat(3,minmax(0,1fr))_minmax(0,1.6fr)] gap-2">
        {QUICK_UNITS.map((n) => {
          const on = typed === "" && units === n;
          return (
            <button key={n} type="button" aria-pressed={on} onClick={() => (setTyped(""), onChange(n))} className={cn(tile(on), "font-display min-h-12 text-[17px] font-bold")}>
              {n}
            </button>
          );
        })}
        <input
          inputMode="numeric"
          aria-label="Другое количество"
          placeholder="Другое"
          value={typed}
          onChange={(e) => type(e.target.value)}
          className={cn(
            "focusable font-display min-h-12 w-full min-w-0 rounded-[var(--r-md)] border bg-[var(--surface)] text-center text-[16px] font-bold placeholder:font-sans placeholder:text-[14px] placeholder:font-normal placeholder:text-[var(--text-muted)]",
            typed ? "border-[var(--accent)]" : "border-[var(--line-strong)]"
          )}
        />
      </div>
    </Section>
  );
}

/** «Было → станет»: последнее, что человек видит перед сохранением. */
function Outcome({ row, after }: { row: ShelfRow; after: number }) {
  return (
    <div aria-live="polite" className="flex items-center justify-between gap-3 px-1">
      <span className="text-[13px] text-[var(--text-muted)]">Остаток</span>
      <span className="font-display tabular flex items-center gap-2 text-[18px] font-bold">
        <span className="text-[var(--text-muted)]">{row.stock}</span>
        <ArrowRight aria-label="станет" className="h-4 w-4 text-[var(--text-faint)]" />
        {after} шт
      </span>
    </div>
  );
}

/** Пояснение появляется с ответом: до него писать не о чем. */
function Note({ draft, onChange }: { draft: FixDraft; onChange(note: string): void }) {
  if (!draft.what) return null;
  return (
    <Textarea label={draft.what === "OTHER" ? "Что случилось (обязательно)" : "Пояснение (необязательно)"} rows={2} maxLength={NOTE_MAX} value={draft.note} onChange={(e) => onChange(e.target.value)} />
  );
}

function Refusal({ text }: { text: string | null }) {
  if (!text) return null;
  return (
    <p role="alert" className="rounded-[var(--r-md)] border border-[#77542A] bg-[#2A211A] px-3 py-2.5 text-[13.5px] text-[#F4CA83]">
      {text}
    </p>
  );
}

function StockFixForm({ product, open, onClose }: { product: AdminProduct; open: boolean; onClose(): void }) {
  const fresh = useProductsByIds(open ? [product.id] : []);
  const [draft, setDraft] = useState<FixDraft>(EMPTY_FIX);
  const [refused, setRefused] = useState<string | null>(null);
  const fix = useFixStock();

  const rows = shelfRows(fresh.data?.[0] ?? product);
  const row = pickedRow(rows, draft);
  const after = stockAfter(row, draft);
  const problem = fixProblem(row, draft);
  const change = (next: Partial<FixDraft>) => {
    setRefused(null);
    setDraft((d) => ({ ...d, ...next }));
  };

  async function save() {
    if (!row || problem) return;
    try {
      const fixed = await fix.mutateAsync({ id: product.id, body: fixBody(row, draft) });
      toast.success(fixedText(rows.length > 1 ? `${product.title}, ${row.name}` : product.title, fixed));
      onClose();
    } catch (e) {
      if (isDoubleSubmit(e)) return;
      setRefused(errorMessage(e, undefined, "Не удалось исправить остаток"));
      if (e instanceof ApiError && MOVED.has(e.code ?? "")) {
        await fresh.refetch();
        setDraft((d) => ({ ...d, units: null }));
      }
    }
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="dialog"
      title="Исправить остаток"
      backClose="stock-fix"
      dirty={draft.what !== null || draft.units !== null}
      footer={
        <div className="flex w-full flex-col gap-2.5">
          <Refusal text={refused} />
          {row && after !== null && <Outcome row={row} after={after} />}
          <Button variant="accent" size="lg" className="w-full" disabled={problem !== null} loading={fix.isPending} onClick={() => void save()}>
            {problem ?? "Исправить"}
          </Button>
        </div>
      }
    >
      <div className="flex flex-col gap-5">
        <p className="text-[14px] text-[var(--text-muted)]">
          {product.title}
          {rows.length === 1 && <span className="tabular"> — сейчас {rows[0].stock} шт</span>}
        </p>
        {rows.length > 1 && <Rows rows={rows} picked={row} onPick={(r) => change({ variantId: r.variantId, units: null })} />}
        <What draft={draft} empty={row?.stock === 0} onPick={(what) => change({ what })} />
        <Link
          href={`/supplies/new?product=${product.id}`}
          className="focusable flex min-h-11 items-center gap-2.5 rounded-[var(--r-md)] border border-dashed border-[var(--line-strong)] px-3 py-2 text-[13.5px] text-[var(--text-muted)] hover:text-[var(--text)]"
        >
          <Truck aria-hidden className="h-4 w-4 shrink-0" />
          Это приехало от поставщика — оформить поставкой
        </Link>
        <Units key={`${row?.variantId}:${row?.stock}`} units={draft.units} onChange={(units) => change({ units })} />
        <Note draft={draft} onChange={(note) => change({ note })} />
      </div>
    </Modal>
  );
}

/** `fixStock(товар)` открывает шторку; элемент отрисовать рядом с экраном. */
export function useStockFix(): { fixStock(p: AdminProduct): void; stockFixUi: ReactNode } {
  const [target, setTarget] = useState<{ product: AdminProduct; turn: number } | null>(null);
  const [open, setOpen] = useState(false);
  return {
    fixStock: (product) => {
      setTarget((t) => ({ product, turn: (t?.turn ?? 0) + 1 }));
      setOpen(true);
    },
    // Новый `turn` — чистая форма при каждом открытии; товар остаётся, пока шторка уезжает.
    stockFixUi: target && <StockFixForm key={target.turn} product={target.product} open={open} onClose={() => setOpen(false)} />,
  };
}
