"use client";

/** Варианты товара: названия правятся здесь, штуки — только показ (меняет их «Исправить остаток» и поставка). */
import { Plus, Trash2 } from "lucide-react";
import type { ProductVariant } from "@shop/core/types";
import { toast } from "@shop/ui/toast";
import { cn } from "@/lib/cn";
import type { ShelfRow } from "../../model/shelf-fix";

const CELL =
  "h-10 rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] px-3 text-[14px] text-[var(--text)] outline-none transition-[border-color,box-shadow] placeholder:text-[var(--text-faint)] hover:border-[var(--border-2)] focus:border-[var(--accent)] focus:shadow-[var(--ring-accent)]";

interface Props {
  variants: ProductVariant[];
  /** Что лежит на полке у сохранённого товара; у нового — ничего. */
  shelf?: readonly ShelfRow[];
  onChange: (v: ProductVariant[]) => void;
}

/** Товар ещё без вариантов, а штуки есть: первый вариант заберёт их все. */
function FirstVariant({ name, units }: { name: string; units: number }) {
  return (
    <p className="mt-2 rounded-[var(--r-md)] border border-[#77542A] bg-[#2A211A] px-3 py-2.5 text-[13px] text-[#F4CA83]">
      Все {units} шт. на полке станут «{name.trim() || "первый вариант"}». Если там разное, поправьте потом через «Исправить остаток».
    </p>
  );
}

export function Variants({ variants, shelf = [], onChange }: Props) {
  const stockOf = (v: ProductVariant) => (v.id ? (shelf.find((r) => r.variantId === v.id)?.stock ?? 0) : 0);
  const loose = shelf.find((r) => r.variantId === null)?.stock ?? 0;
  const remove = (v: ProductVariant, i: number) => {
    const units = stockOf(v);
    if (units > 0) toast.info(`«${v.name}»: на полке ${units} шт. Сначала исправьте остаток до нуля`);
    else onChange(variants.filter((_, j) => j !== i));
  };
  return (
    <div>
      <div className="mb-2 flex items-center justify-between">
        <span className="field-label">Варианты</span>
        <button
          type="button"
          onClick={() => onChange([...variants, { name: "", stock: 0 } as ProductVariant])}
          className="hit focusable font-display flex items-center gap-1 rounded-[var(--r-sm)] text-[11.5px] font-bold uppercase tracking-[0.06em] text-[var(--accent-hi)] transition-colors hover:underline"
        >
          <Plus className="h-3.5 w-3.5" /> Добавить
        </button>
      </div>
      {variants.length === 0 ? (
        <p className="text-[13px] text-[var(--text-faint)]">Добавьте варианты (например, размер), если штуки нужно считать отдельно.</p>
      ) : (
        <div className="flex flex-col gap-2">
          {variants.map((v, i) => (
            <div key={i} className="flex items-center gap-2">
              <input
                value={v.name}
                placeholder="Название"
                aria-label={`Вариант ${i + 1}: название`}
                onChange={(e) => onChange(variants.map((p, j) => (j === i ? { ...p, name: e.target.value } : p)))}
                className={cn(CELL, "min-w-0 flex-1")}
              />
              <span className="tabular w-14 shrink-0 text-right text-[13px] text-[var(--text-muted)]">{stockOf(v)} шт</span>
              <button
                type="button"
                onClick={() => remove(v, i)}
                className="nb-press focusable grid h-10 w-10 shrink-0 place-items-center rounded-[var(--r-md)] border border-[var(--border-2)] bg-[var(--surface-2)] text-[var(--text-muted)] transition-colors hover:border-[color-mix(in_srgb,var(--danger)_45%,transparent)] hover:bg-[color-mix(in_srgb,var(--danger)_14%,transparent)] hover:text-[var(--danger-ink)]"
                aria-label="Удалить вариант"
              >
                <Trash2 className="h-4 w-4" />
              </button>
            </div>
          ))}
        </div>
      )}
      {variants.length > 0 && loose > 0 && <FirstVariant name={variants[0].name} units={loose} />}
    </div>
  );
}
