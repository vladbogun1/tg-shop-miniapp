/** Что рисует общий график рекламы и как подписаны его точки. */
import { formatNumber, toMajor } from "@shop/core/money";
import type { AdMoneyPoint, AdPoint, AdReport } from "./types";

export type ChartMode = "money" | "clicks" | "sales";

/** Бэкенд, откаченный на версию без графика, точек не присылает: тогда остаются одни плитки. */
export function hasSeries(report: Partial<Pick<AdReport, "series">>): boolean {
  return Array.isArray(report.series);
}

/** Деньги вносят по дням: за один день сравнивать нечего, хватает плиток. */
export function chartModes(money: AdMoneyPoint[]): ChartMode[] {
  return money.length > 1 ? ["money", "clicks", "sales"] : ["clicks", "sales"];
}

export function isEmptyChart(mode: ChartMode, points: AdPoint[], money: AdMoneyPoint[]): boolean {
  if (mode === "money") return money.every((p) => p.spendMinor === 0 && p.profitMinor === 0 && p.revenueMinor === 0);
  return points.every((p) => (mode === "clicks" ? p.clicks : p.orders) === 0);
}

/** «2026-12-29» → «29.12», «2026-12-29T15» → «15:00», неделя → «с 29.12». */
export function bucketLabel(key: string, granularity: string): string {
  if (key.includes("T")) return `${key.slice(11, 13)}:00`;
  const day = `${key.slice(8, 10)}.${key.slice(5, 7)}`;
  return granularity === "WEEK" ? `с ${day}` : day;
}

/** Подпись оси: «800 ₴», «1,5 тыс». */
export function axisMoney(minor: number): string {
  const major = toMajor(minor);
  return Math.abs(major) >= 1000
    ? `${formatNumber(major / 1000, "ru-RU", { maximumFractionDigits: 1 })}\u00a0тыс`
    : `${formatNumber(major, "ru-RU", { maximumFractionDigits: 0 })}\u00a0₴`;
}
