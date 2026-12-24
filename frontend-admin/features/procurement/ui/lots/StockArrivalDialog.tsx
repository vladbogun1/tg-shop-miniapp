"use client";

/**
 * «Приход на склад» — окно при быстрой прибавке остатка в списке товаров (ячейка «Остаток», шторка на телефоне).
 * Тот же вопрос «Откуда +N шт?», что в редакторе товара: штуки — разница между тем, что было, и введённым числом
 * (было 5, ввели 6 → +1). Ответ — тело `stockSource` для быстрой правки; без закупки (или поставки) не отпускает.
 * Promise, как у причины списания:
 *
 *   const [askArrival, arrivalUi] = useStockArrival();
 *   const source = await askArrival({ productId, title, priceMinor, units: 1 }); // null — отмена
 */
import { useCallback, useRef, useState, type ReactNode } from "react";
import { Modal } from "@shop/ui/overlay";
import { useStockArrivalOptions } from "../../queries";
import { batchLinesOf, prefilledAnswer, stockSourceOf } from "../../model/lots";
import type { StockSource } from "../../model/types";
import { LotSourcePicker } from "./LotSourcePicker";

export interface StockArrivalAsk {
  productId: string;
  title: string;
  priceMinor: number;
  /** Сколько штук пришло (уже разница, > 0). */
  units: number;
}

function ArrivalBody({ ask, onResult }: { ask: StockArrivalAsk; onResult: (s: StockSource | null) => void }) {
  const options = useStockArrivalOptions(ask.productId);
  if (!options) return <p className="py-6 text-center text-[13px] text-[var(--text-faint)]">Загрузка…</p>;
  return (
    <LotSourcePicker
      units={ask.units}
      lines={batchLinesOf(options.batchLines, null)}
      priceMinor={ask.priceMinor}
      showCost={options.showCost}
      waiting={{ people: options.waitingPeople, units: options.waitingUnits }}
      initial={prefilledAnswer(options, null)}
      submitLabel={`Добавить ${ask.units} шт`}
      onSubmit={(a) => onResult(stockSourceOf(a, ask.units))}
      onCancel={() => onResult(null)}
    />
  );
}

/** Returns `ask(...)` (resolves with the source, or null on cancel) and the element to render. */
export function useStockArrival(): [(a: StockArrivalAsk) => Promise<StockSource | null>, ReactNode] {
  const [current, setCurrent] = useState<StockArrivalAsk | null>(null);
  const resolver = useRef<((s: StockSource | null) => void) | null>(null);

  const ask = useCallback((a: StockArrivalAsk) => {
    resolver.current?.(null);
    setCurrent(a);
    return new Promise<StockSource | null>((resolve) => {
      resolver.current = resolve;
    });
  }, []);

  const onResult = useCallback((s: StockSource | null) => {
    setCurrent(null);
    const res = resolver.current;
    resolver.current = null;
    res?.(s);
  }, []);

  return [
    ask,
    <Modal key="stock-arrival" open={current != null} onClose={() => onResult(null)} size="md" title={current ? `Приход на склад · ${current.title}` : "Приход на склад"}>
      {current && <ArrivalBody key={`${current.productId}:${current.units}`} ask={current} onResult={onResult} />}
    </Modal>,
  ];
}
