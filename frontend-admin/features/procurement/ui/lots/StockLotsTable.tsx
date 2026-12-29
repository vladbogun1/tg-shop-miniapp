"use client";

/**
 * Шаг «Цена и склад» → таблица «откуда, сколько, закупка, доставка, себестоимость, маржа» по партиям склада.
 * Только чтение: закупку поставки правят в самой поставке, а остатка без закупки — в «Старые остатки без закупки».
 * На телефоне строки становятся карточками.
 */
import Link from "next/link";
import type { ReactNode } from "react";
import { cn } from "@/lib/cn";
import { money } from "@/lib/money";
import { dayOf, fxLine, lotMargin, lotName, type ShelfLot, type StockSummary, pctText } from "../../model/lots";
import { LotDot, deliveryNote } from "./parts";

const TD = "align-top px-2.5 py-3 text-right whitespace-nowrap max-sm:p-0 max-sm:text-left max-sm:whitespace-normal";
/** На телефоне у ячейки своя подпись (заголовков таблицы там нет). */
const LABELED =
  "max-sm:before:mb-0.5 max-sm:before:block max-sm:before:font-display max-sm:before:text-[10px] max-sm:before:font-semibold max-sm:before:uppercase max-sm:before:tracking-[.07em] max-sm:before:text-[var(--text-faint)] max-sm:before:content-[attr(data-k)]";
const SUB = "mt-0.5 block text-[11.5px] font-normal text-[var(--text-faint)]";
const ROW = "border-t max-sm:grid max-sm:grid-cols-2 max-sm:gap-x-3 max-sm:gap-y-2 max-sm:px-3.5 max-sm:py-2.5";

function Td({ k, className, children }: { k?: string; className?: string; children: ReactNode }) {
  return (
    <td data-k={k} className={cn(TD, k && LABELED, className)}>
      {children}
    </td>
  );
}

function MarginCell({ cost, priceMinor, empty }: { cost: number | null; priceMinor: number; empty: string }) {
  const m = lotMargin(cost, priceMinor);
  if (!m) return <Td k="Маржа / шт" className="text-[var(--text-faint)]">{cost == null ? empty : "нет цены"}</Td>;
  return (
    <Td k="Маржа / шт" className={cn("font-bold", m.minor < 0 ? "text-[var(--danger-ink)]" : "text-[var(--ok)]")}>
      {money(m.minor)}
      <span className={SUB}>{pctText(m.pct)}</span>
    </Td>
  );
}

/** Откуда у штук без поставки взялась закупка. */
function handNote(l: ShelfLot): string {
  if (l.unitCostMinor == null) return "без поставки, закупка не указана";
  return l.preliminary ? "закупка предварительная — как у прошлой партии" : "закупка вписана вручную";
}

function SourceCell({ l }: { l: ShelfLot }) {
  const sub =
    l.kind === "BATCH"
      ? [l.batchTitle, dayOf(l.arrivedAt), `${l.qtyLeft} из ${l.qtyIn}`]
      : [handNote(l)];
  if (l.next) sub.push("продаются первыми");
  return (
    <td className="min-w-[190px] px-2.5 py-3 pl-3.5 text-left align-top max-sm:col-span-2 max-sm:min-w-0 max-sm:p-0">
      <div className="flex items-start gap-2">
        <LotDot lot={l} className="mt-1" />
        <div className="min-w-0">
          {l.kind === "BATCH" && l.batchId != null ? (
            <Link href={`/preorders/${l.batchId}`} className="font-semibold text-[var(--accent-hi)] hover:underline">
              {lotName(l)}
            </Link>
          ) : (
            <b className="font-semibold text-[var(--ink)]">{lotName(l)}</b>
          )}
          {l.variantName && <span className="text-[var(--text-faint)]"> · {l.variantName}</span>}
          <span className={SUB}>{sub.filter(Boolean).join(" · ")}</span>
          {l.kind !== "BATCH" && l.unitCostMinor == null && (
            <Link href="/supplies?view=opening" className="mt-1 inline-block text-[12px] text-[var(--accent-hi)] hover:underline">
              Вписать закупку
            </Link>
          )}
        </div>
      </div>
    </td>
  );
}

function LotRow({ l, priceMinor }: { l: ShelfLot; priceMinor: number }) {
  return (
    <tr className={cn(ROW, "border-[var(--line)]")}>
      <SourceCell l={l} />
      <Td k="Шт" className="font-bold text-[var(--ink)]">{l.qtyLeft}</Td>
      <Td k="Закупка / шт">
        {l.purchaseUnitMinor != null ? money(l.purchaseUnitMinor) : "—"}
        {fxLine(l) && <span className={SUB}>{fxLine(l)}</span>}
      </Td>
      <Td k="Доставка / шт">
        {l.extraUnitMinor != null ? money(l.extraUnitMinor) : "—"}
        {l.kind === "BATCH" && <span className={SUB}>{deliveryNote(l)}</span>}
      </Td>
      <Td k="Себест. / шт" className="font-bold text-[var(--ink)]">{l.unitCostMinor != null ? money(l.unitCostMinor) : "—"}</Td>
      <MarginCell cost={l.unitCostMinor} priceMinor={priceMinor} empty={l.kind === "BATCH" ? "расходы не внесены" : "нет закупки"} />
    </tr>
  );
}

function Totals({ s }: { s: StockSummary }) {
  const foot = "bg-[var(--bg-2)] font-bold max-sm:bg-transparent";
  return (
    <tfoot className="max-sm:block">
      <tr className={cn(ROW, "border-[var(--line-strong)] text-[var(--ink)] max-sm:bg-[var(--bg-2)]")}>
        <td className={cn(foot, "py-3 pl-3.5 pr-2.5 text-left text-[var(--ink)] max-sm:col-span-2 max-sm:p-0")}>Итого на складе</td>
        <Td k="Шт" className={foot}>{s.units}</Td>
        <Td k="Закупка" className={foot}>
          {s.knownUnits} шт известны
          {s.unknownUnits > 0 && <span className={SUB}>{s.unknownUnits} шт без закупки</span>}
        </Td>
        <Td k="" className={cn(foot, "max-sm:hidden")}>
          {""}
        </Td>
        <Td k="Себест. склада" className={foot}>
          {money(s.costMinor)}
          {s.unknownUnits > 0 && <span className={SUB}>+ {s.unknownUnits} шт ?</span>}
        </Td>
        <Td k="Прибыль со склада" className={cn(foot, "text-[var(--ok)]")}>
          {s.profitMinor != null ? money(s.profitMinor) : "—"}
          {s.knownUnits > 0 && <span className={SUB}>по {s.knownUnits} шт</span>}
        </Td>
      </tr>
    </tfoot>
  );
}

export function StockLotsTable({ shelf, summary, priceMinor }: { shelf: ShelfLot[]; summary: StockSummary; priceMinor: number }) {
  const th = "bg-[var(--bg-2)] px-2.5 py-2.5 font-display text-[10.5px] font-semibold uppercase tracking-[.07em] text-[var(--text-faint)] whitespace-nowrap";
  return (
    <div className="overflow-x-auto border-t border-[var(--line)]">
      <table className="tabular w-full border-collapse text-[13px] max-sm:block">
        <thead className="max-sm:hidden">
          <tr>
            <th className={cn(th, "pl-3.5 text-left")}>Откуда</th>
            <th className={cn(th, "text-right")}>Шт</th>
            <th className={cn(th, "text-right")}>Закупка / шт</th>
            <th className={cn(th, "text-right")}>Доставка / шт</th>
            <th className={cn(th, "text-right")}>Себест. / шт</th>
            <th className={cn(th, "text-right")}>Маржа / шт</th>
          </tr>
        </thead>
        <tbody className="max-sm:block">
          {shelf.map((l) => (
            <LotRow key={l.id} l={l} priceMinor={priceMinor} />
          ))}
        </tbody>
        <Totals s={summary} />
      </table>
    </div>
  );
}
