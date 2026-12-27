/** Период отчёта рекламы. Считается по дню перехода, поэтому расход и заказы одной рекламы стоят рядом. */
import { dayInZone } from "@shop/core/time";

export type AdPeriodToken = "today" | "7d" | "30d" | "month" | "custom";
export interface AdPeriod {
  period: AdPeriodToken;
  from?: string;
  to?: string;
}

export const DEFAULT_PERIOD: AdPeriod = { period: "30d" };

export const PERIOD_OPTIONS: { value: AdPeriodToken; label: string }[] = [
  { value: "today", label: "Сегодня" },
  { value: "7d", label: "7 дн" },
  { value: "30d", label: "30 дн" },
  { value: "month", label: "Этот месяц" },
  { value: "custom", label: "Свой" },
];

/** Сегодня по Киеву: так же дни режет бэкенд. */
export const kyivToday = () => dayInZone("Europe/Kyiv");

export function dayBefore(iso: string): string {
  const d = new Date(`${iso}T12:00:00Z`);
  d.setUTCDate(d.getUTCDate() - 1);
  return d.toISOString().slice(0, 10);
}

export function periodQuery(p: AdPeriod): string {
  const u = new URLSearchParams({ period: p.period });
  if (p.period === "custom" && p.from && p.to) {
    u.set("from", p.from);
    u.set("to", p.to);
  }
  return u.toString();
}

/** Запомненный выбор; испорченное значение — период по умолчанию. */
export function parsePeriod(raw: string | null): AdPeriod {
  if (!raw) return DEFAULT_PERIOD;
  try {
    const p = JSON.parse(raw) as AdPeriod;
    const known = PERIOD_OPTIONS.some((o) => o.value === p.period);
    return known && (p.period !== "custom" || (!!p.from && !!p.to)) ? p : DEFAULT_PERIOD;
  } catch {
    return DEFAULT_PERIOD;
  }
}
