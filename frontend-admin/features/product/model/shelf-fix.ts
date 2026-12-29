/**
 * «Исправить остаток»: на полке нашлось больше или меньше, чем записано. Новое число остатка не вписывают —
 * говорят, что произошло и сколько штук; купленное у поставщика приходит только через «Поставки».
 */
import type { Schemas } from "@shop/core/api/schemas";
import type { AdminProduct } from "./types";

export type ShelfFixBody = Schemas["ShelfFixRequest"];
export type FixWhat = NonNullable<ShelfFixBody["what"]>;

export interface FixOption {
  value: FixWhat;
  title: string;
  note: string;
}

export const FIX_OPTIONS: readonly FixOption[] = [
  { value: "FOUND", title: "Нашли на полке", note: "Штук больше, чем записано" },
  { value: "MISSING", title: "Не хватает", note: "Пересчитали — штук меньше" },
  { value: "BROKEN", title: "Брак", note: "Продать нельзя" },
  { value: "TAKEN", title: "Забрали себе", note: "Для себя, на обзор, в подарок" },
  { value: "MIXED_UP", title: "Перепутали товар", note: "Под этим именем лежало другое" },
  { value: "SOLD_ELSEWHERE", title: "Продали мимо магазина", note: "Заказа в админке нет" },
  { value: "OTHER", title: "Другое", note: "Напишите, что случилось" },
];

export const NOTE_MAX = 500;
export const UNITS_MAX = 9999;

/** Строка остатка: сам товар либо его вариант. */
export interface ShelfRow {
  variantId: string | null;
  name: string;
  stock: number;
}

export function shelfRows(p: AdminProduct): ShelfRow[] {
  const variants = p.variants ?? [];
  if (variants.length === 0) return [{ variantId: null, name: p.title, stock: p.stock ?? 0 }];
  return variants.map((v) => ({ variantId: v.id ?? null, name: v.name, stock: v.stock ?? 0 }));
}

export interface FixDraft {
  /** Имя варианта не ключ: выбранная строка помнится по id; `undefined` — ещё не выбрана. */
  variantId: string | null | undefined;
  what: FixWhat | null;
  units: number | null;
  note: string;
}

export const EMPTY_FIX: FixDraft = { variantId: undefined, what: null, units: null, note: "" };

/** Единственная строка выбрана сама: спрашивать не о чем. */
export function pickedRow(rows: readonly ShelfRow[], draft: FixDraft): ShelfRow | null {
  if (rows.length === 1) return rows[0];
  return rows.find((r) => r.variantId === draft.variantId) ?? null;
}

export const adds = (what: FixWhat | null): boolean => what === "FOUND";

/** Сколько станет на полке; `null` — ещё не всё сказано или столько снять нельзя. */
export function stockAfter(row: ShelfRow | null, draft: FixDraft): number | null {
  if (!row || !draft.what || !draft.units) return null;
  const after = adds(draft.what) ? row.stock + draft.units : row.stock - draft.units;
  return after < 0 ? null : after;
}

/** Чего не хватает, чтобы сохранить; `null` — можно. */
export function fixProblem(row: ShelfRow | null, draft: FixDraft): string | null {
  if (!row) return "Выберите вариант";
  if (!draft.what) return "Выберите, что произошло";
  if (!draft.units) return "Укажите, сколько штук";
  if (stockAfter(row, draft) === null) return `На полке записано только ${row.stock} шт.`;
  if (draft.what === "OTHER" && !draft.note.trim()) return "Напишите, что случилось";
  return null;
}

export function fixBody(row: ShelfRow, draft: FixDraft): ShelfFixBody {
  const note = draft.note.trim();
  return {
    ...(row.variantId ? { variantId: row.variantId } : {}),
    what: draft.what ?? undefined,
    units: draft.units ?? undefined,
    ...(note ? { note } : {}),
    expectedStock: row.stock,
  };
}

/** Что сказать после сохранения: найденное могли ждать по предзаказу. */
export function fixedText(title: string, fixed: Schemas["ShelfFixed"]): string {
  const stock = `«${title}»: теперь ${fixed.stock} шт.`;
  return fixed.promised > 0 ? `${stock} Из них ${fixed.promised} шт. отложено тем, кто ждал` : stock;
}
