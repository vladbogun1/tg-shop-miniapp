/** Поля окна «Расход»: проверка и перевод в копейки. */
import { toMinor } from "@shop/core/money";
import type { AdCurrency, AdSpendInput } from "./types";

export interface SpendForm {
  date: string;
  currency: AdCurrency;
  amount: string;
  rate: string;
}

/** «1 234,50» → 1234.5; не число или меньше нуля → null. */
export function parseNumber(s: string): number | null {
  const t = s.replace(/\s/g, "").replace(",", ".");
  if (!t) return null;
  const n = Number(t);
  return Number.isFinite(n) && n >= 0 ? n : null;
}

/** Готовое тело запроса или текст ошибки. */
export function toSpend(f: SpendForm, today: string): { input: AdSpendInput } | { problem: string } {
  if (!f.date || f.date > today) return { problem: "Выберите день не позже сегодняшнего" };
  const amount = parseNumber(f.amount);
  if (amount === null) return { problem: "Введите сумму" };
  const base = { date: f.date, currency: f.currency, inputMinor: toMinor(amount) };
  if (f.currency === "UAH") return { input: { ...base, fxRate: null } };
  const rate = parseNumber(f.rate);
  return rate ? { input: { ...base, fxRate: rate } } : { problem: "Введите курс доллара" };
}

/** Сколько это в гривнах — подсказка под полем; null — ещё не посчитать. */
export function hryvnias(f: SpendForm): number | null {
  const amount = parseNumber(f.amount);
  const rate = f.currency === "USD" ? parseNumber(f.rate) : 1;
  return amount === null || !rate ? null : toMinor(amount * rate);
}
