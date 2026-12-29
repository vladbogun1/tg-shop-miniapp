"use client";

/** «Исправить»: что не так → как на самом деле → что изменится. До последней кнопки ничего не записывается. */
import { ArrowLeft } from "lucide-react";
import { useState } from "react";
import { Modal } from "@shop/ui/overlay";
import { correctionWays, isReassigning, type Correcting, type CorrectionKind } from "../../model/correction";
import { units } from "../../model/format";
import { goodsOf } from "../../model/goods";
import type { Pair } from "../../model/ledger";
import { useDesk } from "../../queries/desk";
import { Option } from "../common/Option";
import { Thing } from "../common/Thing";
import { CorrectionCheck } from "./CorrectionCheck";
import { GoodsForm, PurchaseForm, QuantityForm, RateForm, TargetForm, type GoodsNames } from "./CorrectionForms";

type Step = { at: "what" } | { at: "enter"; kind: CorrectionKind; start: Correcting | null } | { at: "check"; kind: CorrectionKind; asked: Correcting; names: GoodsNames | null };

const TITLE: Record<CorrectionKind, string> = { GOODS: "Не тот товар", PRICE: "Не та закупка", QTY: "Не то количество", RATE: "Не тот курс", SUPPLY: "Строка из другой поставки" };

export function CorrectionSheet({ pair, onClose }: { pair: Pair; onClose(): void }) {
  const { view } = useDesk();
  const [step, setStep] = useState<Step>({ at: "what" });
  const { received, card, title, variant } = pair.position;
  const goods = card ?? { title: title ?? "Без названия", variant, picture: goodsOf(pair).picture };
  const back = () => setStep(step.at === "check" ? { at: "enter", kind: step.kind, start: step.asked } : { at: "what" });
  const enter = (kind: CorrectionKind) => setStep({ at: "enter", kind, start: null });
  return (
    <Modal open onClose={onClose} title={step.at === "what" ? "Что не так?" : TITLE[step.kind]} size="dialog" backClose="supply-correct">
      <div className="flex flex-col gap-4">
        {step.at !== "what" && (
          <button type="button" onClick={back} className="focusable inline-flex min-h-9 items-center gap-1.5 self-start rounded-[var(--r-sm)] text-[13px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
            <ArrowLeft className="h-4 w-4" aria-hidden />
            Назад
          </button>
        )}
        <Thing goods={goods}>
          <span className="block">
            Поставка №{view.id} · {received > 0 ? `получено ${units(received)}` : "ещё не приехал"}
          </span>
        </Thing>
        {step.at === "what" && (
          <div className="flex flex-col gap-2">
            {correctionWays(view, pair).map((w) => (
              <Option key={w.kind} title={w.title} note={w.note} onClick={() => enter(w.kind)} />
            ))}
          </div>
        )}
        {step.at === "enter" && <Enter pair={pair} step={step} onNext={(asked, names) => setStep({ at: "check", kind: step.kind, asked, names })} />}
        {step.at === "check" && (
          <CorrectionCheck key={JSON.stringify(step.asked)} pair={pair} asked={step.asked} names={step.names} onAsk={(asked) => setStep({ ...step, asked })} onDone={onClose} />
        )}
      </div>
    </Modal>
  );
}

function Enter({ pair, step, onNext }: { pair: Pair; step: Extract<Step, { at: "enter" }>; onNext(asked: Correcting, names: GoodsNames | null): void }) {
  const start = step.start && !isReassigning(step.start) ? step.start : null;
  const form = { pair, start, onNext: (asked: Correcting) => onNext(asked, null) };
  switch (step.kind) {
    case "GOODS":
      return <GoodsForm pair={pair} onNext={onNext} />;
    case "PRICE":
      return <PurchaseForm {...form} />;
    case "QTY":
      return <QuantityForm {...form} />;
    case "RATE":
      return <RateForm {...form} />;
    case "SUPPLY":
      return <TargetForm onPick={(targetId) => onNext({ kind: "SUPPLY", lineId: pair.position.id, targetId }, null)} />;
  }
}
