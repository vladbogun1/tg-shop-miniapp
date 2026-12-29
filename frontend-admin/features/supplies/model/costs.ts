/** Расходы поставки: слова для них и то, что человек ввёл в счёт → команда серверу. Доли и прибыль считает сервер. */
import { money, priceDecimal, toMinor } from "@shop/core/money";
import { amount, typedNumber } from "./format";
import type { SupplyCostCommand, SupplyCostExpense, SupplyCostRow, SupplyCostTerms, SupplyCostView, SupplySalesView, SupplySoldLine } from "./types";
import { cleanValue } from "./value";

export type CostKind = SupplyCostExpense["kind"];
export type CostMethod = NonNullable<SupplyCostExpense["method"]>;
export type CostGap = SupplyCostView["gaps"][number];

const HOME = "UAH";

export const COST_KIND: Record<CostKind, string> = {
  FREIGHT: "Международная доставка",
  CUSTOMS: "Таможня",
  BROKER: "Брокер",
  DOMESTIC: "Доставка по Украине",
  BANK: "Комиссия банка",
  OTHER: "Другое",
};

export const COST_METHOD: Record<CostMethod, { title: string; note: string }> = {
  BY_QTY: { title: "По количеству", note: "Одинаковая сумма на каждую единицу" },
  BY_VALUE: { title: "По стоимости", note: "Чем дороже товар, тем больше его доля" },
  BY_WEIGHT: { title: "По весу", note: "Нужен вес одной штуки каждого товара" },
  MANUAL: { title: "Вручную", note: "Сами впишете сумму на каждую позицию" },
};

export const COST_GAP: Record<CostGap, string> = {
  GOODS_COMING: "Приехали не все товары",
  BOX_OPEN: "Коробка ещё не зачислена",
  THINGS_ASIDE: "Есть отложенные вещи",
  FREIGHT_UNKNOWN: "Не указано, как оплачена доставка",
  FREIGHT_WAITING: "Ждём счёт за доставку",
  BILL_MISSING: "Счёт за доставку есть, но сумма не внесена",
  BILL_UNEXPECTED: "Доставка отмечена как оплаченная, но на неё внесён счёт",
  NO_RATE: "У расхода нет курса",
  NO_PRICE: "Не у всех товаров известна закупка",
  NOT_SPREAD: "Расход не распределён по товарам",
};

/** Счёт за доставку до нас. То, что продавец напечатал в самом заказе, — часть заказа. */
export const isBill = (e: SupplyCostExpense) => e.kind === "FREIGHT" && !e.charge;

/** Плитка «Доставка»: сумма счетов или почему её нет. */
export function freightText(c: SupplyCostView): { text: string; waiting: boolean } {
  const bills = c.expenses.filter(isBill);
  if (bills.length > 0) {
    if (bills.some((e) => e.uahMinor === null)) return { text: "Нужен курс", waiting: true };
    return { text: money(bills.reduce((sum, e) => sum + (e.uahMinor ?? 0), 0)), waiting: false };
  }
  if (c.freight === "INCLUDED") return { text: "Включена", waiting: false };
  if (c.freight === "FREE") return { text: "Бесплатно", waiting: false };
  return { text: c.freight === "UNKNOWN" ? "Не указана" : "Ждём счёт", waiting: true };
}

/** Что ещё потрачено, кроме закупки и доставки до нас. */
export const otherCosts = (c: SupplyCostView) => c.expensesMinor - c.expenses.filter(isBill).reduce((sum, e) => sum + (e.uahMinor ?? 0), 0);

/** Все деньги, которые ушли; невозвращённое за неприехавшее в закупку товара не входит, но потрачено. */
export const spentOf = (c: SupplyCostView) => c.purchaseMinor + c.expensesMinor + c.unreturnedMinor;

/** Во сколько обошлась штука вместе с расходами. Пока доставка не известна, это ещё не вся цена. */
export function unitText(l: Pick<SupplySoldLine, "unitMinor" | "average">): string {
  if (l.unitMinor === null) return l.average ? "Закупка известна не вся" : "Закупка неизвестна";
  return `${l.average ? "Обошлась в среднем" : "Обошлась"} ${money(l.unitMinor)}`;
}

/** Что стало с пришедшими штуками; пока ничего не купили, сказать нечего. */
export function soldText(l: Pick<SupplySoldLine, "sold" | "reserved" | "left">): string | null {
  if (l.sold === 0 && l.reserved === 0) return null;
  return [l.sold > 0 && `Продано ${l.sold}`, l.reserved > 0 && `ждёт оплаты ${l.reserved}`, l.left > 0 ? `осталось ${l.left}` : "больше нет"].filter(Boolean).join(", ");
}

/** Подпись под прибылью. Пока расходы не закрыты, она ещё изменится. */
export function profitNote(s: SupplySalesView): string {
  if (s.sold === 0) return "Продаж пока нет";
  if (s.profitMinor === null) return "Не у всех известна закупка";
  return s.preliminary ? "Предварительно" : "Расходы учтены";
}

export interface CostDraft {
  /** null — новый расход. */
  id: string | null;
  kind: CostKind;
  /** Деньги вернулись: сумма вычитается. */
  back: boolean;
  /** Расход, часть которого вернули. */
  compensates: string | null;
  amount: string;
  currency: string;
  rate: string;
  spentOn: string;
  note: string;
  method: CostMethod | null;
  /** Вес штуки в граммах или сумма на позицию — по строке заказа. */
  parts: Record<string, string>;
  /** Только эти позиции; пусто — все. Выбирают их в старом разделе, здесь только не теряем. */
  lineIds: string[];
  /** Сумма напечатана в заказе: менять можно только распределение. */
  charge: boolean;
}

export function newCost(kind: CostKind, more: Partial<CostDraft> = {}): CostDraft {
  return { id: null, kind, back: false, compensates: null, amount: "", currency: HOME, rate: "", spentOn: "", note: "", method: null, parts: {}, lineIds: [], charge: false, ...more };
}

const typedMinor = (minor: number) => typedNumber(priceDecimal(minor));

/** @param rows веса уже известны серверу — подставляем их */
export function costOf(e: SupplyCostExpense, rows: readonly SupplyCostRow[]): CostDraft {
  const method = e.method ?? e.used;
  const parts =
    method === "MANUAL"
      ? Object.fromEntries(Object.entries(e.parts).map(([line, minor]) => [line, typedMinor(minor)]))
      : knownWeights(rows);
  return {
    id: e.id,
    kind: e.kind,
    back: e.amountMinor < 0,
    compensates: e.compensates,
    amount: typedMinor(Math.abs(e.amountMinor)),
    currency: e.currency,
    rate: e.rate === null ? "" : typedNumber(e.rate),
    spentOn: e.spentOn ?? "",
    note: e.note ?? "",
    method,
    parts,
    lineIds: e.lineIds,
    charge: e.charge,
  };
}

export const knownWeights = (rows: readonly SupplyCostRow[]): Record<string, string> =>
  Object.fromEntries(rows.filter((r) => r.weightG !== null).map((r) => [r.lineId, String(r.weightG)]));

export interface CostLine {
  lineId: string;
  title: string;
  units: number;
}

/** Позиции заказа для ручных долей: пришедшее вместо другого товара лежит на той же строке. */
export function costLines(rows: readonly SupplyCostRow[], only: readonly string[]): CostLine[] {
  const lines = new Map<string, CostLine>();
  for (const r of rows) {
    if (only.length > 0 && !only.includes(r.lineId)) continue;
    const known = lines.get(r.lineId);
    if (known) known.units += r.units;
    else lines.set(r.lineId, { lineId: r.lineId, title: [r.title ?? "Без названия", r.variant].filter(Boolean).join(" · "), units: r.units });
  }
  return [...lines.values()];
}

/** Сколько ещё не разложено вручную; null — в какой-то из сумм опечатка. */
export function leftToSpread(d: CostDraft, lines: readonly CostLine[]): number | null {
  let left = moneyOf(d.amount) ?? 0;
  for (const l of lines) {
    const typed = d.parts[l.lineId] ?? "";
    const part = typed.trim() === "" ? 0 : moneyOf(typed);
    if (part === null) return null;
    left -= part;
  }
  return left;
}

function moneyOf(typed: string): number | null {
  const clean = cleanValue("money", typed);
  return clean === null || clean === "" ? null : toMinor(clean);
}

function weights(d: CostDraft, lines: readonly CostLine[]): Record<string, number> | null {
  const out: Record<string, number> = {};
  for (const l of lines) {
    const typed = (d.parts[l.lineId] ?? "").trim();
    if (!/^[1-9]\d{0,5}$/.test(typed)) return null;
    out[l.lineId] = Number(typed);
  }
  return out;
}

function lackOf(d: CostDraft, rate: string | null): string | null {
  if (d.currency !== HOME && !rate) return "Укажите курс: сколько гривен за единицу валюты";
  if (d.back && d.compensates === null && d.note.trim() === "") return "Напишите, за что вернули деньги";
  return d.method === null ? "Выберите способ распределения, чтобы увидеть новый расчёт" : null;
}

/** Команда из введённого или то, чего не хватает: по нему человек понимает, почему кнопка молчит. */
export function termsOf(d: CostDraft, lines: readonly CostLine[]): { terms: SupplyCostTerms } | { missing: string } {
  const sum = moneyOf(d.amount);
  if (!sum) return { missing: d.kind === "FREIGHT" && !d.back ? "Введите сумму счёта" : "Введите сумму" };
  const rate = d.currency === HOME ? "" : cleanValue("rate", d.rate);
  const missing = lackOf(d, rate);
  if (missing !== null) return { missing };
  const parts = partsOf(d, lines);
  if ("missing" in parts) return parts;
  return {
    terms: {
      kind: d.kind,
      amountMinor: d.back ? -sum : sum,
      currency: d.currency,
      rate: rate || undefined,
      spentOn: d.spentOn || undefined,
      note: d.note.trim() || undefined,
      method: d.method ?? undefined,
      lineIds: d.method === "MANUAL" ? undefined : d.lineIds,
      parts: parts.parts,
      compensates: d.compensates ?? undefined,
    },
  };
}

function partsOf(d: CostDraft, lines: readonly CostLine[]): { parts: Record<string, number> | undefined } | { missing: string } {
  if (d.method === "BY_WEIGHT") {
    const parts = weights(d, lines);
    return parts ? { parts } : { missing: "Укажите вес одной штуки в граммах у каждой позиции" };
  }
  if (d.method !== "MANUAL") return { parts: undefined };
  const left = leftToSpread(d, lines);
  if (left === null) return { missing: "Проверьте суммы по позициям" };
  if (left !== 0) return { missing: left > 0 ? `Осталось разложить ${amount(left, d.currency)}` : `Разложено больше счёта на ${amount(-left, d.currency)}` };
  return { parts: Object.fromEntries(lines.map((l) => [l.lineId, moneyOf(d.parts[l.lineId] ?? "") ?? 0])) };
}

/** Чего требует сервер сверх самого счёта. */
export interface CostConsent {
  again: boolean;
  belowZero: boolean;
  reason: string;
}

export function costCommand(d: CostDraft, terms: SupplyCostTerms, yes: CostConsent): SupplyCostCommand {
  return { action: d.id === null ? "ADD" : "CHANGE", expenseId: d.id ?? undefined, terms, again: yes.again, belowZero: yes.belowZero, reason: yes.reason.trim() || undefined };
}
