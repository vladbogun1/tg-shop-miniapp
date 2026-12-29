/** «Что заказать»: чего ждут покупатели и что из этого человек выбрал в новую поставку. */
import type { Demand } from "@/features/procurement";
import type { SupplyWish } from "./types";

export type WantedChip = "ALL" | "TODO" | "GOING" | "STOCK";
export const WANTED_CHIPS: readonly WantedChip[] = ["ALL", "TODO", "GOING", "STOCK"];

/** Больше сервер в одной строке не примет. */
export const QTY_MAX = 9999;

const fits: Record<WantedChip, (d: Demand) => boolean> = {
  ALL: () => true,
  TODO: (d) => d.openBatchId === null,
  GOING: (d) => d.openBatchId !== null,
  STOCK: (d) => d.stock > 0,
};

export const wantedKey = (d: Pick<Demand, "productId" | "variantId">) => `${d.productId}/${d.variantId ?? ""}`;

/** Сначала то, чего ждёт больше людей. */
export function wanted(rows: readonly Demand[], chip: WantedChip, words: string): Demand[] {
  const parts = words.trim().toLowerCase().split(/\s+/).filter(Boolean);
  return rows
    .filter((d) => fits[chip](d) && parts.every((w) => `${d.title} ${d.variantName ?? ""}`.toLowerCase().includes(w)))
    .sort((a, b) => b.people - a.people || b.units - a.units);
}

export const wantedCount = (rows: readonly Demand[], chip: WantedChip) => rows.filter(fits[chip]).length;

/** Выбранное: ключ товара и сколько его заказать. */
export type Picked = ReadonlyMap<string, number>;

export function togglePick(picked: Picked, d: Demand): Picked {
  const next = new Map(picked);
  if (!next.delete(wantedKey(d))) next.set(wantedKey(d), Math.min(QTY_MAX, Math.max(1, d.units)));
  return next;
}

export const setPick = (picked: Picked, d: Demand, qty: number): Picked => new Map(picked).set(wantedKey(d), qty);

/** Товар мог исчезнуть из спроса или уже поехать, пока человек выбирал: такого в поставку не берём. */
export function chosen(rows: readonly Demand[], picked: Picked): SupplyWish[] {
  return rows.filter(fits.TODO).flatMap((d) => {
    const qty = picked.get(wantedKey(d));
    return qty === undefined ? [] : [{ productId: d.productId, variantId: d.variantId ?? undefined, qty }];
  });
}
