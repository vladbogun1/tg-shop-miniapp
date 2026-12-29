"use client";

/**
 * Пара «у поставщика → в магазине». Слева то, что стоит в заказе (кусок скрина и что с него прочитано), справа —
 * карточка, на которую придут штуки. Одна сетка на обе стороны, чтобы название, вариант и числа стояли напротив.
 */
import { Check, ChevronRight, X } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "@/lib/cn";
import { lacks, preparing } from "../../model/card";
import { headText, whyText, type Pair } from "../../model/ledger";
import { useDesk } from "../../queries/desk";
import type { PairActions } from "./pair-actions";
import { LeftSide } from "./PairLeft";
import { RightSide } from "./PairRight";

const GRID =
  "relative isolate grid min-w-0 grid-cols-[minmax(0,1fr)_var(--mid)_minmax(0,1fr)] grid-rows-[repeat(5,auto)] overflow-hidden rounded-[var(--r-lg)] border border-[var(--line)] bg-[var(--surface)] shadow-[var(--shadow-1)] [--mid:25px] md:[--mid:38px] xl:[--mid:48px]";
function Sign({ pair }: { pair: Pair }) {
  const good = pair.state === "same";
  return (
    <span
      aria-hidden
      className={cn(
        "z-[2] col-start-2 row-span-3 row-start-2 grid h-[25px] w-[25px] place-items-center self-center justify-self-center rounded-full border border-[#47474B] bg-[#232326] font-display text-[17px] font-bold shadow-[0_2px_8px_#0005] md:h-[34px] md:w-[34px] md:text-[21px]",
        good || pair.state === "fresh" ? "text-[#54D98A]" : "text-[#F6B84B]",
      )}
    >
      {good ? <Check className="h-[60%] w-[60%]" /> : pair.state === "fresh" ? "+" : pair.state === "off" ? <X className="h-[55%] w-[55%]" /> : "?"}
    </span>
  );
}

/** Полоса под парой: почему она ждёт и одна кнопка, которая это решает. */
function Todo({ pair, actions }: { pair: Pair; actions: PairActions }) {
  const desk = useDesk();
  const p = pair.position;
  const ask = pair.asks[0];
  let button: ReactNode = null;
  if (desk.editable) {
    if (ask && !ask.hidden) button = <TodoButton onClick={() => actions.onAsk(ask.id)}>Разобрать</TodoButton>;
    else if (pair.state === "choose") button = <TodoButton onClick={() => actions.onPick(pair)}>Выбрать товар</TodoButton>;
    else if (pair.state === "look") {
      const saving = desk.value("NAME", p.id, p.fields.NAME) === "LOOKED" && p.fields.NAME !== "LOOKED";
      button = <TodoButton done={saving} onClick={() => desk.edit("NAME", p.id, "LOOKED", p.fields.NAME)}>{saving ? "Подтверждено" : "Совпадает со скрином"}</TodoButton>;
    } else if (pair.state === "fresh") button = <TodoButton onClick={() => actions.onCard(pair)}>Карточка товара</TodoButton>;
  }
  const why = pair.state === "fresh" ? freshText(pair) : whyText(pair);
  if (!why && !button) return null;
  return (
    <div className="col-span-full flex min-h-12 items-center justify-between gap-3 border-t border-[var(--line)] bg-[#202022] px-2.5 py-1 text-[13px] leading-snug md:px-4">
      <span className="min-w-0 py-1.5">{why}</span>
      {button}
    </div>
  );
}

function freshText(pair: Pair): string {
  const card = pair.fresh;
  if (!card) return "Точно такого у нас нет";
  if (preparing(card)) return "ИИ готовит карточку";
  if (card.state === "FAILED") return "Карточка не подготовилась";
  if (card.sameTitle) return "Название уже занято другой карточкой";
  return lacks(card).length === 0 ? "Карточка готова" : "Точно такого у нас нет. Нужна новая карточка";
}

function TodoButton({ children, onClick, done }: { children: ReactNode; onClick: () => void; done?: boolean }) {
  return (
    <button type="button" onClick={onClick} disabled={done} className="focusable flex min-h-11 shrink-0 items-center gap-1 rounded-[var(--r-sm)] text-right font-semibold text-[#F4CA83] hover:text-[#FFE0A8] disabled:text-[#54D98A]">
      {children}
      {done ? <Check className="h-4 w-4" aria-hidden /> : <ChevronRight className="h-4 w-4" aria-hidden />}
    </button>
  );
}

export function PairRow({ pair, actions }: { pair: Pair; actions: PairActions }) {
  return (
    <article id={`pair-${pair.position.id}`} aria-label={`Строка ${pair.no}. ${headText(pair)}`} className={cn(GRID, "scroll-mt-20", pair.state === "off" && "opacity-60")}>
      <span aria-hidden className="col-start-1 row-span-5 row-start-1 -z-[1] bg-[#FAFAFA]" />
      <span aria-hidden className="col-start-2 row-span-5 row-start-1 -z-[1] bg-[linear-gradient(90deg,#FAFAFA_49%,#37373A_49%,#37373A_51%,var(--surface)_51%)]" />
      <LeftSide pair={pair} actions={actions} />
      <Sign pair={pair} />
      <RightSide pair={pair} actions={actions} />
      <Todo pair={pair} actions={actions} />
    </article>
  );
}
