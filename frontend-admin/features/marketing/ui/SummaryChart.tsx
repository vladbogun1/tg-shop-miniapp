"use client";

/**
 * График под итогами рекламы. Одна ось на график: деньги, переходы и продажи переключаются, а не накладываются.
 * Оранжевый — то, что реклама принесла, стальной — с чем сравниваем. Грузится отдельно (recharts тяжёлый).
 */
import { Area, AreaChart, Bar, BarChart, CartesianGrid, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { CHART_COLORS } from "@/components/charts/chart";
import { money } from "@/lib/money";
import { axisMoney, bucketLabel, type ChartMode } from "../model/chart";
import type { AdMoneyPoint, AdPoint } from "../model/types";

const C = CHART_COLORS;
const axis = { tick: { fill: C.axis, fontSize: 11 }, tickLine: false, axisLine: { stroke: C.grid } } as const;
const margin = { top: 8, right: 8, left: 0, bottom: 0 };

interface Line {
  label: string;
  value: string;
  color?: string;
}

interface TipProps<T> {
  active?: boolean;
  payload?: readonly { payload?: T }[];
}

function tip<T extends { bucket: string }>(granularity: string, lines: (p: T) => Line[]) {
  return function Tip({ active, payload }: TipProps<T>) {
    const p = payload?.[0]?.payload;
    if (!active || !p) return null;
    return (
      <div className="min-w-[150px] rounded-[var(--r-md)] border border-[var(--line-strong)] bg-[var(--surface)] px-3 py-2 text-[12px] shadow-[var(--shadow-3)]">
        <div className="mb-1.5 font-display text-[11px] font-semibold text-[var(--text-muted)]">{bucketLabel(p.bucket, granularity)}</div>
        {lines(p).map((l) => (
          <div key={l.label} className="flex items-center justify-between gap-4 leading-relaxed">
            <span className="flex items-center gap-1.5 text-[var(--text-muted)]">
              <span className="h-2.5 w-2.5 rounded-[2px]" style={{ background: l.color }} />
              {l.label}
            </span>
            <span className="tabular font-semibold text-[var(--text)]">{l.value}</span>
          </div>
        ))}
      </div>
    );
  };
}

const moneyLines = (p: AdMoneyPoint): Line[] => [
  { label: "Прибыль", value: money(p.profitMinor), color: C.accent },
  { label: "Расход", value: money(p.spendMinor), color: C.steel },
  { label: "Итог", value: money(p.profitMinor - p.spendMinor) },
];
const clickLines = (p: AdPoint): Line[] => [{ label: "Переходы", value: String(p.clicks), color: C.accent }];
const saleLines = (p: AdPoint): Line[] => [
  { label: "Продано", value: String(p.sales), color: C.accent },
  { label: "Заказы", value: String(p.orders), color: C.steel },
];

interface Props {
  mode: ChartMode;
  granularity: string;
  points: AdPoint[];
  money: AdMoneyPoint[];
}

export default function SummaryChart({ mode, granularity, points, money: cash }: Props) {
  const x = <XAxis dataKey="bucket" tickFormatter={(k) => bucketLabel(String(k), granularity)} minTickGap={16} {...axis} />;
  const grid = <CartesianGrid stroke={C.grid} vertical={false} />;
  if (mode === "clicks") {
    return (
      <ResponsiveContainer width="100%" height="100%">
        <AreaChart data={points} margin={margin}>
          <defs>
            <linearGradient id="adsClicksFill" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={C.accent} stopOpacity={0.45} />
              <stop offset="100%" stopColor={C.accent} stopOpacity={0} />
            </linearGradient>
          </defs>
          {grid}
          {x}
          <YAxis allowDecimals={false} width={44} {...axis} />
          <Tooltip cursor={{ stroke: C.axis, strokeDasharray: "3 3" }} content={tip(granularity, clickLines)} />
          <Area
            type="monotone"
            dataKey="clicks"
            stroke={C.accent}
            strokeWidth={2}
            fill="url(#adsClicksFill)"
            dot={points.length <= 14 ? { r: 3, fill: C.accent, fillOpacity: 1, strokeWidth: 0 } : false}
            activeDot={{ r: 4.5, stroke: "var(--surface)", strokeWidth: 2 }}
            isAnimationActive={false}
          />
        </AreaChart>
      </ResponsiveContainer>
    );
  }
  const isMoney = mode === "money";
  const data: (AdMoneyPoint | AdPoint)[] = isMoney ? cash : points;
  const bar = { radius: [4, 4, 0, 0] as [number, number, number, number], maxBarSize: 22, isAnimationActive: false };
  return (
    <ResponsiveContainer width="100%" height="100%">
      <BarChart data={data} margin={margin} barGap={2}>
        {grid}
        {x}
        <YAxis allowDecimals={false} width={isMoney ? 60 : 32} tickFormatter={isMoney ? (v) => axisMoney(Number(v)) : undefined} {...axis} />
        <Tooltip cursor={{ fill: C.cursor }} content={isMoney ? tip(granularity, moneyLines) : tip(granularity, saleLines)} />
        <ReferenceLine y={0} stroke={C.axis} strokeOpacity={0.5} />
        <Bar dataKey={isMoney ? "spendMinor" : "orders"} fill={C.steel} {...bar} />
        <Bar dataKey={isMoney ? "profitMinor" : "sales"} fill={C.accent} {...bar} />
      </BarChart>
    </ResponsiveContainer>
  );
}
