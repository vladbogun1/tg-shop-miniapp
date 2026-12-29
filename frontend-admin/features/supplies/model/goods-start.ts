/** Новая поставка с уже выбранным товаром: сколько штук каждого варианта. */
import type { AdminProduct } from "@/features/product";
import type { SupplyWish } from "./types";
import { QTY_MAX } from "./wanted";

export interface GoodsRow {
  /** null — товар без вариантов. */
  variantId: string | null;
  name: string;
  stock: number;
}

export function goodsRows(p: Pick<AdminProduct, "title" | "stock" | "variants">): GoodsRow[] {
  const variants = p.variants ?? [];
  if (variants.length === 0) return [{ variantId: null, name: p.title, stock: p.stock ?? 0 }];
  return variants.map((v) => ({ variantId: v.id ?? null, name: v.name, stock: v.stock ?? 0 }));
}

/** Один товар — одна штука; какие варианты приедут, решает человек. */
export const firstQty = (rows: readonly GoodsRow[]): number[] => rows.map(() => (rows.length === 1 ? 1 : 0));

export function goodsWishes(productId: string, rows: readonly GoodsRow[], qty: readonly number[]): SupplyWish[] {
  return rows.flatMap((r, i) => {
    const n = Math.min(QTY_MAX, qty[i] ?? 0);
    return n > 0 ? [{ productId, variantId: r.variantId ?? undefined, qty: n }] : [];
  });
}
