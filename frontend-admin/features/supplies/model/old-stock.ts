/** Закупка старых остатков: что вписали в строки → цены, которые уйдут на сервер. Прибыль считает сервер. */
import { priceDecimal, toMinor } from "@shop/core/money";
import type { SupplyOldGoods, SupplyOldPrice } from "./types";
import { cleanValue } from "./value";

/** Вписанное, но ещё не записанное: строка → текст поля. */
export type Typed = ReadonlyMap<string, string>;

export const OLD_CHIPS = ["MISSING", "ALL"] as const;
export type OldChip = (typeof OLD_CHIPS)[number];
/** Столько цен сервер берёт за один раз. */
export const OLD_MAX = 500;

/** Группа держится за свои партии и нынешнюю цену: изменилась она на сервере — вписанное к ней уже не относится. */
export const oldKey = (g: SupplyOldGoods) => `${g.productId}/${g.variantId ?? ""}/${g.unitMinor ?? ""}/${g.lots.join()}`;
export const oldName = (g: SupplyOldGoods) => (g.variant ? `${g.title}, ${g.variant}` : g.title);

const written = (g: SupplyOldGoods) => (g.unitMinor === null ? "" : priceDecimal(g.unitMinor));
export const fieldOf = (g: SupplyOldGoods, typed: Typed) => typed.get(oldKey(g)) ?? written(g);

/** Новая цена строки; `undefined` — менять нечего, `"BAD"` — такое число записать нельзя. */
export function newUnit(g: SupplyOldGoods, typed: Typed): number | null | undefined | "BAD" {
  const text = typed.get(oldKey(g));
  if (text === undefined) return undefined;
  const clean = cleanValue("money", text);
  if (clean === null) return "BAD";
  const unit = clean === "" ? null : toMinor(clean);
  return unit === g.unitMinor ? undefined : unit;
}

export function typeIn(typed: Typed, rows: readonly SupplyOldGoods[], text: string): Typed {
  const next = new Map(typed);
  for (const g of rows) next.set(oldKey(g), text);
  return next;
}

/** Что записать; строки с ошибкой считаются отдельно, чтобы их не потерять молча. */
export function oldPrices(rows: readonly SupplyOldGoods[], typed: Typed): { prices: SupplyOldPrice[]; bad: number } {
  const prices: SupplyOldPrice[] = [];
  let bad = 0;
  for (const g of rows) {
    const unit = newUnit(g, typed);
    if (unit === "BAD") bad++;
    else if (unit !== undefined) prices.push({ lots: g.lots, productId: g.productId, variantId: g.variantId, wasMinor: g.unitMinor, unitMinor: unit });
  }
  return { prices, bad };
}

/** Фильтр смотрит на записанную закупку, а не на вписанную: строка не исчезает из-под рук. */
export function oldRows(rows: readonly SupplyOldGoods[], chip: OldChip, words: string): SupplyOldGoods[] {
  const asked = words.toLowerCase().split(/\s+/).filter(Boolean);
  return rows.filter((g) => (chip === "ALL" || g.unitMinor === null) && asked.every((w) => oldName(g).toLowerCase().includes(w)));
}

/** Закупка не ниже розницы — почти всегда опечатка или цена за всю партию. */
export const overPrice = (g: SupplyOldGoods, unit: number | null) => unit !== null && unit >= g.priceMinor;
