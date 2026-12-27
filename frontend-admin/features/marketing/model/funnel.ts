import { formatNumber } from "@shop/core/money";
import { toPercent } from "@shop/core/percent";

/** Доля шага воронки: подпись («2,4 %») и ширина полоски. */
export function ratio(part: number, all: number): { label: string; width: number } {
  if (all <= 0) return { label: "—", width: 0 };
  const pct = toPercent(part / all);
  const label = pct > 0 && pct < 0.1 ? "< 0,1 %" : `${formatNumber(pct, "ru-RU", { maximumFractionDigits: pct < 10 ? 1 : 0 })} %`;
  return { label, width: Math.min(100, pct) };
}
