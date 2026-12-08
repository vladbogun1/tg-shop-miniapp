"use client";

import { toast } from "@shop/ui/toast";
import { lotSourceProblem, raiseLabel, stockSourceOf, type StockSource } from "@/features/procurement";
import { stockRaiseRows } from "../../model/form";
import { S } from "../../model/steps";
import type { ProductFormState } from "./use-product-form";

/**
 * «Откуда +N шт?» при сохранении товара: ответ на каждую строку, где добавили штуки, уходит в том же теле
 * сохранения (`stockSource` у товара и у вариантов). Нет ответа или в нём нет закупки — не сохраняем и ведём
 * на шаг «Цена и склад» (у нового товара вопрос стоит в той же короткой форме).
 */
export function useStockSources(form: ProductFormState, creating: boolean) {
  const { f, baseStockRef, lotSources, go } = form;

  /** Тела по `LotRaise.key`; null — есть вопрос без ответа (тост уже показан). */
  return function collect(): Record<string, StockSource> | null {
    const out: Record<string, StockSource> = {};
    for (const r of stockRaiseRows(f, baseStockRef.current)) {
      const a = lotSources[r.key] ?? null;
      const problem = lotSourceProblem(a);
      if (problem || !a) {
        toast.error(`Откуда ${raiseLabel(r)}: ${(problem ?? "").toLowerCase()}${creating ? "" : " — на шаге «Цена и склад»"}`);
        if (!creating) go(S.pricing);
        return null;
      }
      out[r.key] = stockSourceOf(a, r.units);
    }
    return out;
  };
}
