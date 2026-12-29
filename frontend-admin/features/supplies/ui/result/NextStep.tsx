"use client";

/** Большая кнопка зафиксированного заказа. Что делать дальше, решил сервер; здесь только открывают нужное место. */
import { useRouter } from "next/navigation";
import { useState, type ReactNode } from "react";
import { suppliesApi } from "../../api";
import { costOf, isBill, newCost } from "../../model/costs";
import { stepText, units } from "../../model/format";
import { nextCard, undecided } from "../../model/shelf";
import { orderSums } from "../../model/shipment";
import type { SupplyShelfCard, SupplyStep } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useStage } from "../../queries/receiving";
import { useCosts } from "../../queries/result";
import { ActionBar } from "../common/ActionBar";
import { CostSheet } from "./CostSheet";
import { FreightSheet } from "./FreightSheet";

const NONE = { questions: 0, look: 0, choose: 0, onHand: false };

export function NextStep({ shelf, onCard }: { shelf: readonly SupplyShelfCard[]; onCard(productId: string): void }) {
  const { view } = useDesk();
  const router = useRouter();
  const step = view.nextAction;
  if (step === "RECEIVE") return <Receive />;
  if (step === "ENTER_FREIGHT") return view.finance ? <Freight /> : <Bar step="NOTHING" note="Счёт за доставку внесёт админ с правом «Финансы»" onAction={() => router.push("/supplies")} />;
  if (step === "RESOLVE") return <Resolve />;
  if (step === "COMPLETE_CARDS" || step === "PUBLISH") {
    const card = nextCard(shelf, step);
    return <Bar step={step} disabled={!card} onAction={() => card && onCard(card.productId)} />;
  }
  // О скрытых товарах старых поставок сервер не напоминает, но и «всё выполнено» рядом с ними было бы неправдой.
  const note = view.phase !== "CANCELLED" && shelf.some(undecided) ? "Есть товары, которых покупатели не видят" : undefined;
  return step === "NOTHING" ? <Bar step={step} note={note} onAction={() => router.push("/supplies")} /> : null;
}

function Bar({ step, note, disabled, onAction }: { step: SupplyStep; note?: ReactNode; disabled?: boolean; onAction(): void }) {
  const text = stepText(step, NONE);
  return <ActionBar action={text.action} note={note ?? text.note} disabled={disabled} onAction={onAction} />;
}

/** Отложенное лежит на этом же экране выше: ведём к нему и ставим фокус на первую вещь. */
function toAside() {
  const place = document.querySelector<HTMLElement>("[data-aside]");
  place?.scrollIntoView({ block: "start" });
  place?.querySelector<HTMLElement>("li button")?.focus({ preventScroll: true });
}

/** Открыть пересчёт следующей коробки или вернуться в уже начатый. */
function useOpenBox() {
  const desk = useDesk();
  const { view } = desk;
  const [, setStage] = useStage();
  const counting = view.boxes.some((b) => b.state === "COUNTING");
  const start = async () => {
    const done = await desk.act("open", undefined, (head) => suppliesApi.openBox(view.id, null, head), true);
    if (done) setStage("count");
  };
  return { counting, busy: desk.lane.acting !== null || desk.settling, open: () => (counting ? setStage("count") : void start()) };
}

/** Отложенное не мешает принять то, что ещё едет: следующая коробка может прийти раньше ответа поставщика. */
function Resolve() {
  const { view } = useDesk();
  const { counting, busy, open } = useOpenBox();
  const next = counting || orderSums(view).waiting > 0;
  const note = (
    <>
      {stepText("RESOLVE", NONE).note}.{" "}
      {next && (
        <button type="button" disabled={busy} onClick={open} className="focusable min-h-9 rounded-[var(--r-sm)] text-left font-medium text-[var(--accent-hi)] pointer-coarse:min-h-11">
          {counting ? "Продолжить пересчёт коробки" : "Следующая коробка уже приехала?"}
        </button>
      )}
    </>
  );
  return <Bar step="RESOLVE" note={note} onAction={toAside} />;
}

function Receive() {
  const { view } = useDesk();
  const { counting, busy, open } = useOpenBox();
  return (
    <ActionBar
      action={counting ? "Продолжить пересчёт" : "Получить коробку"}
      note={view.sums.received > 0 ? `На склад зачислено ${units(view.sums.received)}` : "Зачислим только то, что вы пересчитаете"}
      loading={busy}
      onAction={open}
    />
  );
}

function Freight() {
  const costs = useCosts();
  const [open, setOpen] = useState<"ways" | "bill" | null>(null);
  const c = costs.data;
  // Счёт уже внесён, но без курса его не посчитать — открываем его, а не новый.
  const unrated = c?.expenses.find((e) => isBill(e) && e.uahMinor === null);
  const close = () => setOpen(null);
  return (
    <>
      <Bar step="ENTER_FREIGHT" disabled={!c} onAction={() => setOpen(unrated ? "bill" : "ways")} />
      {c && open === "ways" && <FreightSheet costs={c} onBill={() => setOpen("bill")} onClose={close} />}
      {c && open === "bill" && <CostSheet costs={c} start={unrated ? costOf(unrated, c.rows) : newCost("FREIGHT")} onClose={close} />}
    </>
  );
}
