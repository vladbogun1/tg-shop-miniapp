"use client";

/**
 * «Откуда +N шт?» по каждой строке, где редактор товара добавил штуки: у товара без вариантов — одна, у товара с
 * вариантами — по одной на вариант («Откуда +2 шт · Чёрная?»). Ответ держит редактор (`answers` по `LotRaise.key`)
 * и кладёт в тело сохранения; без ответа с закупкой сохранить нельзя. Вопрос открывается с закупкой прошлой партии
 * этой строки (её видит только админ с «Финансами»). «Добавить» сворачивает вопрос, «Отмена» возвращает штуки строки.
 * Поставки в вопросе — только этой строки (вариант считается отдельно). Спрашивается у всех админов и у нового товара.
 */
import { useEffect, useState } from "react";
import { useStockArrivalOptions } from "../../queries";
import { batchLinesOf, DEFAULT_LOT_SOURCE, lotSourceSummary, prefilledAnswer, raiseLabel, type LotRaise, type LotSourceAnswer } from "../../model/lots";
import type { BatchLineOption, StockArrivalOptions } from "../../model/types";
import { LotSourcePicker } from "./LotSourcePicker";

export interface RaiseQuestionsProps {
  /** null — новый товар, ещё не сохранён. */
  productId: string | null;
  priceMinor: number;
  raises: LotRaise[];
  answers: Record<string, LotSourceAnswer>;
  onAnswer: (key: string, a: LotSourceAnswer | null) => void;
  /** «Отмена»: вернуть штуки строки к тем, что были при открытии. */
  onRevert: (r: LotRaise) => void;
}

/** Строки поставок этой строки склада: у нового варианта (ещё без id) поставок нет. */
export function raiseLines(all: BatchLineOption[], r: LotRaise): BatchLineOption[] {
  if (r.variantId == null && r.name != null) return [];
  return batchLinesOf(all, r.variantId);
}

/** «Чёрная: +2 шт из поставки №4 · Белая: +1 шт · новое поступление». */
export function raisesSummary(all: BatchLineOption[], raises: LotRaise[], answers: Record<string, LotSourceAnswer>): string {
  return raises
    .map((r) => `${r.name ? `${r.name}: ` : ""}${lotSourceSummary(answers[r.key] ?? DEFAULT_LOT_SOURCE, r.units, raiseLines(all, r))}`)
    .join(" · ");
}

interface QuestionProps {
  options: StockArrivalOptions;
  priceMinor: number;
  r: LotRaise;
  answer: LotSourceAnswer | null;
  onAnswer: (a: LotSourceAnswer | null) => void;
  onRevert: () => void;
}

function RaiseQuestion({ options, priceMinor, r, answer, onAnswer, onRevert }: QuestionProps) {
  const [folded, setFolded] = useState(false);
  const lines = raiseLines(options.batchLines, r);
  // The prefilled price counts as an answer even if the admin never touches the picker (only while there is none:
  // «Отмена» clears it and removes the row in the same update).
  useEffect(() => {
    if (!answer) onAnswer(prefilledAnswer(options, r.variantId));
  }, [answer, onAnswer, options, r.variantId]);
  if (folded) {
    return (
      <p className="flex flex-wrap items-baseline gap-x-2 rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface)] px-3 py-2 text-[12.5px] text-[var(--text-muted)]">
        <span>
          {r.name && <b className="font-semibold text-[var(--ink)]">{r.name}: </b>}
          {lotSourceSummary(answer ?? DEFAULT_LOT_SOURCE, r.units, lines)}
        </span>
        <button type="button" className="font-semibold text-[var(--accent-hi)] hover:underline" onClick={() => setFolded(false)}>
          изменить
        </button>
      </p>
    );
  }
  return (
    <LotSourcePicker
      key={r.units}
      units={r.units}
      title={raiseLabel(r)}
      lines={lines}
      priceMinor={priceMinor}
      showCost={options.showCost}
      submitLabel={`Добавить ${r.units} шт`}
      initial={answer ?? prefilledAnswer(options, r.variantId)}
      onChange={onAnswer}
      onSubmit={(a) => {
        onAnswer(a);
        setFolded(true);
      }}
      onCancel={() => {
        onAnswer(null);
        onRevert();
      }}
    />
  );
}

export function RaiseQuestions({ productId, priceMinor, raises, answers, onAnswer, onRevert }: RaiseQuestionsProps) {
  const options = useStockArrivalOptions(productId);
  if (!options || !raises.length) return null;
  const waiting = { people: options.waitingPeople, units: options.waitingUnits };
  return (
    <div className="flex flex-col gap-2.5">
      {waiting.people > 0 && (
        <p className="text-[12.5px] text-[var(--text-muted)]">
          В очереди ждут: <b className="font-semibold text-[var(--ink)]">{waiting.people} чел. · {waiting.units} шт</b> — после сохранения штуки сначала забронируются им.
        </p>
      )}
      {raises.map((r) => (
        <RaiseQuestion
          key={r.key}
          options={options}
          priceMinor={priceMinor}
          r={r}
          answer={answers[r.key] ?? null}
          onAnswer={(a) => onAnswer(r.key, a)}
          onRevert={() => onRevert(r)}
        />
      ))}
    </div>
  );
}
