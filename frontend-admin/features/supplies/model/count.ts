/**
 * Строка пересчёта коробки одним значением: так она ждёт в очереди правок и так же её сравнивает сервер
 * (`BoxCounts.Counted.said`). Пусто — не считали, и это не ноль.
 */
import type { EditQueue } from "./edit-queue";
import type { SupplyCount, SupplySheetMark, SupplySheetRow } from "./types";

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

/** Товар, который добавили в пересчёт сами. */
export interface FoundGoods {
  goods: string;
  title: string;
  variant: string | null;
  picture: string | null;
}

export interface CountLine extends FoundGoods {
  /** Слова поставщика — чтобы найти строку по тому, что написано на вещи. */
  words: string[];
  marks: SupplySheetMark[];
  said: string;
  added: boolean;
}

const GONE = "Товар удалён из каталога";

/** Строки пересчёта: ведомость сервера, добавленное сейчас и числа, которые ждут связи с прошлого раза. */
export function countLines(rows: readonly SupplySheetRow[], found: readonly FoundGoods[], queue: EditQueue, box: string): CountLine[] {
  const known = new Set(rows.map((r) => r.goods));
  const lines: CountLine[] = rows.map((r) => ({ ...r, title: r.title ?? GONE, added: r.words.length === 0 }));
  const add = (g: FoundGoods) => {
    if (known.has(g.goods)) return;
    known.add(g.goods);
    lines.push({ ...g, words: [], marks: [], said: "", added: true });
  };
  found.forEach(add);
  for (const e of queue) {
    if (e.field !== "COUNT") continue;
    const place = countPlace(e.target);
    if (place.box === box && e.after !== "") add({ goods: place.goods, title: counted(e.after)?.title || "Товар ещё не сохранён", variant: null, picture: null });
  }
  return lines;
}

/** Каждое слово запроса есть в названии, варианте или словах поставщика. */
export function matches(line: CountLine, text: string): boolean {
  const all = [line.title, line.variant ?? "", ...line.words].join(" ").toLowerCase();
  return text
    .toLowerCase()
    .split(/\s+/)
    .every((word) => all.includes(word));
}

/** Как прочитать значение строки в предупреждении о споре. */
export function countText(value: string): string {
  const c = counted(value);
  if (!c) return "не считали";
  return `${c.again ?? c.counted} шт.${c.damaged > 0 ? `, брак ${c.damaged}` : ""}`;
}
