"use client";

import dynamic from "next/dynamic";
import { useState } from "react";
import { CHART_COLORS } from "@/components/charts/chart";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Skeleton } from "@/components/ui/Skeleton";
import { cn } from "@/lib/cn";
import { money } from "@/lib/money";
import { chartModes, hasSeries, isEmptyChart, type ChartMode } from "../model/chart";
import type { AdPeriod } from "../model/period";
import { summarize, type AdSummary } from "../model/totals";
import type { AdLink, AdMoneyReport, AdReport } from "../model/types";
import { useAdMoney, useAdReport } from "../queries";
import { FunnelFigures, MoneyFigures, Warning } from "./bits";

const SummaryChart = dynamic(() => import("./SummaryChart"), { ssr: false, loading: () => <Skeleton className="h-full w-full" /> });

const MODES: Record<ChartMode, { label: string; legend: { label: string; color: string }[] }> = {
  money: {
    label: "Деньги",
    legend: [
      { label: "Расход", color: CHART_COLORS.steel },
      { label: "Прибыль", color: CHART_COLORS.accent },
    ],
  },
  clicks: { label: "Переходы", legend: [] },
  sales: {
    label: "Продажи",
    legend: [
      { label: "Заказы", color: CHART_COLORS.steel },
      { label: "Продано", color: CHART_COLORS.accent },
    ],
  },
};

function Prices({ s }: { s: AdSummary }) {
  const parts = [s.perClick !== null && `переход ${money(s.perClick)}`, s.perSale !== null && `продажа ${money(s.perSale)}`].filter(Boolean);
  return parts.length > 0 ? <p className="text-[12.5px] text-[var(--text-muted)]">В среднем: {parts.join(", ")}</p> : null;
}

/** Почему итогу нельзя верить полностью. */
function Doubts({ s }: { s: AdSummary }) {
  const unknown = s.money?.unknownCost ?? 0;
  if (s.missingSpend === 0 && unknown === 0) return null;
  return (
    <div className="mt-2 flex flex-col gap-1">
      {s.missingSpend > 0 && <Warning text={`Платных ссылок без внесённого расхода: ${s.missingSpend}. На самом деле потрачено больше.`} />}
      {unknown > 0 && <Warning text={`Заказов без себестоимости: ${unknown}. Их прибыль сюда не вошла.`} />}
    </div>
  );
}

function ChartBlock({ report, cash }: { report: AdReport; cash: AdMoneyReport | null }) {
  const [picked, setPicked] = useState<ChartMode | null>(null);
  const series = cash?.series ?? [];
  const modes = chartModes(series);
  const mode = picked && modes.includes(picked) ? picked : modes[0];
  return (
    <>
      <div className="mb-2 mt-4 flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <SegmentedControl size="sm" options={modes.map((value) => ({ value, label: MODES[value].label }))} value={mode} onChange={setPicked} />
        <div className="flex flex-wrap gap-x-4 gap-y-1 text-[12px] text-[var(--text-muted)]">
          {MODES[mode].legend.map((l) => (
            <span key={l.label} className="flex items-center gap-1.5">
              <span className="h-2.5 w-2.5 rounded-[2px]" style={{ background: l.color }} aria-hidden />
              {l.label}
            </span>
          ))}
        </div>
      </div>
      <div className="h-[220px] min-w-0" data-testid="ads-summary-chart">
        {isEmptyChart(mode, report.series, series) ? (
          <p className="grid h-full place-items-center text-[13px] text-[var(--text-faint)]">За эти дни показывать нечего</p>
        ) : (
          <SummaryChart mode={mode} granularity={report.granularity} points={report.series} money={series} />
        )}
      </div>
    </>
  );
}

/** Вся реклама вместе за выбранный период: плитки и график. Пока грузится новый период, прошлые цифры приглушены. */
export function AdsSummary({ links, period }: { links: AdLink[]; period: AdPeriod }) {
  const reportQ = useAdReport(period);
  const moneyQ = useAdMoney(period);
  if (!reportQ.data || moneyQ.isLoading) return <Skeleton className="mb-4 h-[420px] w-full" />;
  const cash = moneyQ.data ?? null;
  const stale = reportQ.isPlaceholderData || moneyQ.isPlaceholderData;
  const s = summarize(links, reportQ.data.rows, cash);
  return (
    <section aria-label="Итого по всей рекламе" aria-busy={stale} data-testid="ads-summary" className={cn("panel mb-4 min-w-0 p-4 transition-opacity", stale && "opacity-60")}>
      <div className="mb-3 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <h2 className="section-title">Итого по всей рекламе</h2>
        <Prices s={s} />
      </div>
      <div className={cn("grid min-w-0 grid-cols-2 gap-2 sm:grid-cols-4", s.money && "xl:grid-cols-8")}>
        {s.money && <MoneyFigures m={{ ...s.money, unknownCost: 0 }} />}
        <FunnelFigures row={s.row} />
      </div>
      <Doubts s={s} />
      {hasSeries(reportQ.data) && <ChartBlock report={reportQ.data} cash={cash} />}
    </section>
  );
}
