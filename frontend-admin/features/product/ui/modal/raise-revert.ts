import type { LotRaise } from "@/features/procurement";
import type { ProductFormState } from "./use-product-form";

/** «Отмена» в «Откуда +N шт?»: штуки строки — как при открытии формы (новый вариант и новый товар — 0). */
export function useRevert(x: Pick<ProductFormState, "f" | "set" | "baseStockRef">) {
  const { f, set, baseStockRef } = x;
  return (r: LotRaise) => {
    const base = baseStockRef.current;
    if (r.key === "") return set("stock", String(base.stock));
    set(
      "variants",
      f.variants.map((v, i) => {
        if (v.id ? v.id !== r.key : `new:${i}` !== r.key) return v;
        return { ...v, stock: v.id ? (base.variants[v.id] ?? 0) : 0 };
      })
    );
  };
}
