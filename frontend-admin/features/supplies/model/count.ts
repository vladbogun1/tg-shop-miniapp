/**
 * Строка пересчёта коробки одним значением: так она ждёт в очереди правок и так же её сравнивает сервер
 * (`BoxCounts.Counted.said`). Пусто — не считали, и это не ноль.
 */
import type { SupplyCount } from "./types";

export interface Counted {
  counted: number;
  /** Второй пересчёт: его просят, когда вещей оказалось больше, чем ждали. */
  again: number | null;
  damaged: number;
  /** Сколько штук какой строки заказа — по меткам поставщика. */
  marked: Record<string, number>;
  /** Только у вещи, которой нет в магазине. */
  title: string;
}

export const UNKNOWN = "?";
export const COUNT_MAX = 9999;

const byNumber = (a: string, b: string) => Number(a) - Number(b);

export function said(c: Counted | null): string {
  if (!c) return "";
  const marks = Object.keys(c.marked)
    .sort(byNumber)
    .map((id) => `${id}=${c.marked[id]}`)
    .join(",");
  return [c.counted, c.again ?? "", c.damaged, marks, c.title].join(";");
}

export function counted(value: string): Counted | null {
  if (value === "") return null;
  const [n, again, damaged, marks, ...title] = value.split(";");
  const marked: Record<string, number> = {};
  for (const m of marks ? marks.split(",") : []) {
    const [id, units] = m.split("=");
    marked[id] = Number(units);
  }
  return { counted: Number(n), again: again === "" ? null : Number(again), damaged: Number(damaged), marked, title: title.join(";") };
}

/** Число назвали заново: прежний повторный пересчёт к нему не относится, а брака и меток не больше, чем штук. */
export function recounted(was: Counted | null, n: number, title: string): Counted {
  const marks = was ? Object.values(was.marked).reduce((a, b) => a + b, 0) : 0;
  return { counted: n, again: null, damaged: Math.min(was?.damaged ?? 0, n), marked: marks <= n ? (was?.marked ?? {}) : {}, title: was?.title ?? title };
}

/** Адрес строки в очереди правок. */
export const countTarget = (box: string, goods: string) => `${box}|${goods}`;

export function countPlace(target: string): { box: string; goods: string } {
  const cut = target.indexOf("|");
  return { box: target.slice(0, cut), goods: target.slice(cut + 1) };
}

export function countCommand(goods: string, after: string, before: string): SupplyCount {
  const c = counted(after);
  return { goods, title: c?.title || null, counted: c?.counted ?? null, again: c?.again ?? null, damaged: c?.damaged ?? 0, marked: c?.marked ?? {}, expected: before };
}

/** Как прочитать значение строки в предупреждении о споре. */
export function countText(value: string): string {
  const c = counted(value);
  if (!c) return "не считали";
  return `${c.again ?? c.counted} шт.${c.damaged > 0 ? `, брак ${c.damaged}` : ""}`;
}
