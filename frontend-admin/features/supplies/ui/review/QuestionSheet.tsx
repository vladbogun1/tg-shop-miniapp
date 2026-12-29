"use client";

/**
 * Вопросы по заказу, один за другим: кусок скрина, почему спрашиваем, ответы и на что они влияют. Ответил — сразу
 * следующий; порядок держит сервер, поэтому «следующий» — первый в обновлённом списке.
 */
import { CircleCheck, ZoomIn } from "lucide-react";
import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { suppliesApi } from "../../api";
import { questions } from "../../model/format";
import { currentAsk, pairOf } from "../../model/ledger";
import type { SupplyAsk, SupplyPlace } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { OriginalCrop } from "../ledger/OriginalCrop";
import { AnswerForm } from "./AnswerForm";
import { CandidateList } from "./CandidateList";

interface Props {
  /** Вопрос, с которого начали; пусто — с первого. */
  opened: string | null;
  onClose(): void;
  onOriginal(place: SupplyPlace): void;
}

export function QuestionSheet({ opened, onClose, onOriginal }: Props) {
  const desk = useDesk();
  const asks = desk.view.questions;
  // Отвечённый вопрос остаётся на экране с отметкой, пока не дочитана поставка с его итогом.
  const [sent, setSent] = useState<{ ask: SupplyAsk; value: string } | null>(null);
  const waiting = sent !== null && (desk.lane.acting !== null || desk.settling);
  const ask = waiting ? sent.ask : currentAsk(asks, opened);
  const open = asks.filter((q) => !q.hidden).length;

  const answer = async (value: string) => {
    if (!ask) return;
    setSent({ ask, value });
    const body = { questionId: ask.id, fingerprint: ask.fingerprint, answer: value };
    const done = await desk.act("answer", body, (head) => suppliesApi.answer(desk.view.id, body, head), true);
    if (!done) setSent(null);
  };

  return (
    <Modal open onClose={onClose} title={open > 0 ? `Осталось: ${questions(open)}` : "Вопросы по заказу"} size="lg" backClose="supply-question">
      {ask ? (
        <Question key={ask.id + ask.fingerprint} ask={ask} sending={waiting ? sent.value : null} onAnswer={(v) => void answer(v)} onOriginal={onOriginal} onClose={onClose} />
      ) : (
        <div className="flex flex-col items-center gap-3 py-10 text-center" role="status">
          <CircleCheck className="h-12 w-12 text-[var(--ok)]" aria-hidden />
          <b className="text-[18px]">Все вопросы решены</b>
          <Button variant="accent" size="lg" onClick={onClose}>
            Вернуться к сверке
          </Button>
        </div>
      )}
    </Modal>
  );
}

function Question({ ask, sending, onAnswer, onOriginal, onClose }: { ask: SupplyAsk; sending: string | null; onAnswer(v: string): void; onOriginal(p: SupplyPlace): void; onClose(): void }) {
  const desk = useDesk();
  const line = pairOf(desk.pairs, ask)?.position ?? null;
  if (ask.hidden) {
    return (
      <div className="flex flex-col items-start gap-3 py-4 text-[14px] leading-relaxed">
        <p>Остались вопросы о закупочных ценах. На них ответит админ с правом «Финансы», остальное уже разобрано.</p>
        <Button onClick={onClose}>Вернуться к сверке</Button>
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      <Shots ask={ask} onOriginal={onOriginal} />
      {line && (
        <p className="text-[13px] text-[var(--text-muted)]">
          В заказе: {line.titleRu ?? line.title}
          {(line.variantRu ?? line.variant) && ` · ${line.variantRu ?? line.variant}`}
        </p>
      )}
      <div>
        {ask.reason && <p className="text-[14px] text-[#F6B84B]">{ask.reason}</p>}
        <h2 className="mt-1 text-[19px] font-bold leading-snug">{ask.prompt}</h2>
        {ask.consequence && <p className="mt-1.5 text-[13px] text-[var(--text-muted)]">{ask.consequence}</p>}
      </div>
      {ask.answer === "PRODUCT" && line && <CandidateList supplyId={desk.view.id} lineId={line.id} chosen={sending} busy={sending !== null} onPick={onAnswer} />}
      <AnswerForm ask={ask} sending={sending} onAnswer={onAnswer} />
      <span role="status" className="sr-only">
        {sending !== null ? "Ответ принят" : ""}
      </span>
    </div>
  );
}

/** Куски скринов, из-за которых возник вопрос. */
function Shots({ ask, onOriginal }: { ask: SupplyAsk; onOriginal(p: SupplyPlace): void }) {
  const { view } = useDesk();
  if (ask.places.length === 0) return null;
  return (
    <div className="flex flex-col gap-2 rounded-[var(--r-lg)] bg-[#FAFAFA] p-3">
      {ask.places.map((p, i) => (
        <button key={i} type="button" disabled={!view.finance} aria-label="Открыть скрин целиком" onClick={() => onOriginal(p)} className="focusable block w-full rounded-[var(--r-md)]">
          <OriginalCrop view={view} place={p} />
        </button>
      ))}
      {view.finance && (
        <span className="flex items-center gap-1.5 text-[12px] text-[#6D6D73]">
          <ZoomIn className="h-3.5 w-3.5" aria-hidden />
          Нажмите, чтобы открыть скрин целиком
        </span>
      )}
    </div>
  );
}
