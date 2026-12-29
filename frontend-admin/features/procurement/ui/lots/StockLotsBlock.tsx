"use client";

/**
 * Шаг «Цена и склад» в редакторе товара: сколько на полке, из каких партий и по какой закупке. Только показ: штуки
 * меняет кнопка-действие (`action`, «Исправить остаток»), закупку — поставка или «Старые остатки без закупки».
 * Без права «Финансы» (или пока себестоимость не загружена) — одно число.
 */
import type { ReactNode } from "react";
import { money } from "@/lib/money";
import { useProductCost } from "../../queries";
import { lotName, shelfLots, stockSummary, type ShelfLot, type StockSummary } from "../../model/lots";
import { StockBar } from "./parts";
import { StockLotsTable } from "./StockLotsTable";

export interface StockLotsBlockProps {
  productId: string;
  /** Цена из формы: по ней считается маржа партий. */
  priceMinor: number;
  /** Сколько сейчас на полке (с вариантами — их сумма). */
  total: number;
  action: ReactNode;
}

/** «Продаются сверху вниз: сначала старый остаток, потом №2, потом №4». */
function fifoNote(shelf: ShelfLot[]): string {
  const names = [...new Set(shelf.map((l) => (l.kind === "BATCH" ? `№${l.batchId}` : lotName(l).toLowerCase())))];
  if (names.length < 2) return "Продаются сверху вниз: первой уходит штука из верхней строки.";
  return `Продаются сверху вниз: сначала ${names[0]}, потом ${names.slice(1).join(", потом ")}.`;
}

/** Заголовок блока: «11 шт · средняя себестоимость …» и строка под ним. */
function restingHead(s: StockSummary, total: number) {
  const headline = `${total} шт${s.avgCostMinor != null ? ` · средняя себестоимость ${money(s.avgCostMinor)}` : ""}`;
  if (!s.units) return { headline, sub: "на складе пусто" };
  if (!s.knownUnits) return { headline, sub: "закупка не указана" };
  return { headline, sub: `по ${s.knownUnits} шт с известной закупкой${s.unknownUnits ? ` · ${s.unknownUnits} шт без закупки` : ""}` };
}

function Head({ label, headline, sub, action }: { label: string; headline: string; sub?: string; action: ReactNode }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 p-3.5">
      <div className="flex min-w-0 flex-col gap-0.5">
        <span className="field-label">{label}</span>
        <span className="tabular font-display text-[17px] font-extrabold text-[var(--ink)]">{headline}</span>
        {sub && <span className="text-[12.5px] text-[var(--text-muted)]">{sub}</span>}
      </div>
      {action}
    </div>
  );
}

const BOX = "overflow-hidden rounded-[var(--r-lg)] border border-[var(--line)] bg-[var(--surface-2)]";

export function StockLotsBlock({ productId, priceMinor, total, action }: StockLotsBlockProps) {
  const cost = useProductCost(productId);
  if (!cost) {
    return (
      <section aria-label="Остаток" className={BOX}>
        <Head label="Остаток" headline={`${total} шт`} action={action} />
      </section>
    );
  }
  const shelf = shelfLots(cost.lots);
  const s = stockSummary(shelf, priceMinor);
  return (
    <section aria-label="Склад по партиям" className={BOX}>
      <Head label="Склад по партиям" {...restingHead(s, total)} action={action} />
      {shelf.length > 0 && (
        <>
          <div className="px-3.5 pb-3.5">
            <StockBar lots={shelf} legend={false} />
          </div>
          <StockLotsTable shelf={shelf} summary={s} priceMinor={priceMinor} />
          <p className="flex items-center gap-2 border-t border-[var(--line)] px-3.5 py-2.5 text-[12px] text-[var(--text-faint)]">{fifoNote(shelf)}</p>
        </>
      )}
    </section>
  );
}
