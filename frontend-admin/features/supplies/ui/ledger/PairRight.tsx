"use client";

import { ArrowLeftRight, ArrowRightLeft, Merge, PackageX, Split, Undo2, Wrench, X } from "lucide-react";
import type { ReactNode } from "react";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { correctionWays } from "../../model/correction";
import { soldText } from "../../model/costs";
import { goodsOf } from "../../model/goods";
import { headText, missingText, type Pair } from "../../model/ledger";
import { lineSteps, type LineStep } from "../../model/order";
import { receivedText, waitingOf } from "../../model/shipment";
import type { SupplyPosition, SupplyView } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useSoldLine } from "../../queries/result";
import { EditableValue } from "./EditableValue";
import type { PairActions } from "./pair-actions";

const RIGHT = "col-start-3 min-w-0 pl-1 pr-2.5 md:pl-3 md:pr-4";

const ASKING = "text-[#F6B84B]";
const HEAD_TONE: Partial<Record<Pair["state"], string>> = { same: "text-[#54D98A]", fresh: "text-[#54D98A]", off: "text-[var(--text-muted)]" };

/** После фиксации ждать — нормально: жёлтым не пугаем, зелёным отмечаем пришедшее целиком. */
const fixedTone = (pair: Pair) => (waitingOf(pair.position) === 0 && pair.position.received > 0 ? "text-[#54D98A]" : "text-[var(--text-muted)]");

const fixedText = (view: SupplyView, pair: Pair) => (view.phase === "CANCELLED" ? "Не приедет" : receivedText(pair.position));

/** В магазине: карточка, на которую придут штуки. */
export function RightSide({ pair, actions }: { pair: Pair; actions: PairActions }) {
  const { editable, view } = useDesk();
  const fixed = view.phase !== "READING" && view.phase !== "REVIEW" && pair.state !== "off";
  const side = goodsOf(pair);
  const menu = useMenu(pair, actions);
  const locked = !editable || pair.state === "off";
  const open = fixed || pair.fresh ? actions.onCard : actions.onPick;
  return (
    <>
      <div className={cn(RIGHT, "row-start-1 flex min-h-[42px] items-center justify-between gap-1 font-display text-[12px] font-semibold", fixed ? fixedTone(pair) : (HEAD_TONE[pair.state] ?? ASKING))}>
        <span className="min-w-0">{fixed ? fixedText(view, pair) : headText(pair)}</span>
        {menu.length > 0 && <ActionMenu title={side.title} items={menu} label="Действия со строкой" />}
      </div>
      <button
        type="button"
        onClick={() => open(pair)}
        disabled={fixed ? !pair.position.card : locked}
        className={cn(RIGHT, "row-start-2 flex flex-col items-start gap-2 text-left sm:flex-row sm:gap-3.5", side.similar && "opacity-60")}
      >
        <Image imageKey={side.picture} alt="" size={300} className="h-[74px] w-[74px] shrink-0 rounded-[var(--r-md)] md:h-[94px] md:w-[94px]" />
        <span className="min-w-0">
          <b className="block break-words text-[13px] font-semibold leading-[1.32] text-[var(--text)] md:text-[15px]">{side.title}</b>
          {side.note && <span className="mt-1 block text-[12px] leading-snug text-[var(--text-muted)]">{side.note}</span>}
        </span>
      </button>
      <div className={cn(RIGHT, "row-start-3 pb-1 pt-2 text-[13px] leading-snug md:text-[14px]", side.similar && "opacity-60")}>
        {side.variant}
        <Unnamed pair={pair} />
      </div>
      <div className={cn(RIGHT, "row-start-4 flex min-h-12 items-center justify-between gap-1 font-display text-[16px] font-bold md:text-[19px]")}>
        <Retail pair={pair} />
        {!locked && <Swap onClick={() => actions.onPick(pair)} />}
      </div>
      <div className={cn(RIGHT, "row-start-5 pb-3 text-[12px] leading-snug text-[var(--text-muted)]")}>
        <Stock pair={pair} shown={fixed} />
      </div>
    </>
  );
}

function Unnamed({ pair }: { pair: Pair }) {
  const { card } = pair.position;
  if (!card || card.missing.length === 0) return null;
  return <span className="block text-[12px] text-[var(--text-muted)]">В карточке не указано: {missingText(card)}</span>;
}

/** Остаток до и после прихода; у зафиксированного заказа — ещё и видят ли товар покупатели. */
function Stock({ pair, shown }: { pair: Pair; shown: boolean }) {
  const { stock } = pair;
  const { card } = pair.position;
  return (
    <>
      {stock && <span>Остаток {stock.now}</span>}
      {stock && stock.now !== stock.after && (
        <>
          {" "}
          → <b className="text-[var(--text)]">{stock.after}</b>
        </>
      )}
      {shown && <Sold position={pair.position} />}
      {shown && card?.active && <span className="block">На сайте</span>}
    </>
  );
}

/** Что стало со штуками именно этой поставки: на складе могут лежать и другие. */
function Sold({ position }: { position: SupplyPosition }) {
  const line = useSoldLine(position);
  const text = line && soldText(line);
  return text && <span className="tabular block text-[var(--text)]">{text}</span>;
}

function Swap({ onClick }: { onClick: () => void }) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-label="Выбрать другой товар"
      title="Выбрать другой товар"
      className="focusable grid h-9 w-9 shrink-0 place-items-center rounded-[var(--r-md)] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:h-11 pointer-coarse:w-11"
    >
      <ArrowLeftRight className="h-4 w-4" />
    </button>
  );
}

/** Цена продажи. У товара, который уже есть, поставка её не меняет — только показывает. */
function Retail({ pair }: { pair: Pair }) {
  const { card } = pair.position;
  if (card) return card.priceMinor > 0 ? <span className="tabular">{money(card.priceMinor)}</span> : <span className="text-[14px] text-[var(--text-muted)]">Цена при приёмке</span>;
  if (!pair.fresh) return <span className="text-[var(--text-muted)]">—</span>;
  return <EditableValue field="CARD_PRICE" target={pair.fresh.key} server={pair.fresh.values.CARD_PRICE} kind="money" sign="₴" label="Цена продажи" empty={pair.fresh.suggestedMinor === null ? "Цена при приёмке" : `≈ ${money(pair.fresh.suggestedMinor)}`} className="tabular" />;
}

const STEP: Record<LineStep, { label: string; icon: ReactNode }> = {
  SPLIT: { label: "Разделить на части", icon: <Split className="h-4 w-4" /> },
  JOIN: { label: "Собрать обратно", icon: <Merge className="h-4 w-4" /> },
  MOVE: { label: "Перенести в другую поставку", icon: <ArrowRightLeft className="h-4 w-4" /> },
  TAKE_BACK: { label: "Вернуть в прежнюю поставку", icon: <Undo2 className="h-4 w-4" /> },
  CANCEL: { label: "Не приедет", icon: <PackageX className="h-4 w-4" /> },
};

function useMenu(pair: Pair, actions: PairActions): MenuItem[] {
  const desk = useDesk();
  const { onCorrect } = actions;
  const steps: MenuItem[] = lineSteps(desk.view, pair).map((step) => ({ key: step, ...STEP[step], danger: step === "CANCEL", onSelect: () => actions.onStep(step, pair) }));
  if (onCorrect && correctionWays(desk.view, pair).length > 0) steps.unshift({ key: "correct", label: "Исправить", icon: <Wrench className="h-4 w-4" />, onSelect: () => onCorrect(pair) });
  if (!desk.editable) return steps;
  const p = pair.position;
  const state = (value: string) => desk.edit("STATE", p.id, value, p.fields.STATE);
  if (p.state === "SKIPPED") return [{ key: "back", label: "Вернуть в заказ", icon: <Undo2 className="h-4 w-4" />, onSelect: () => state("") }];
  if (p.state !== "ACTIVE") return [];
  const items: MenuItem[] = [{ key: "pick", label: "Выбрать другой товар", icon: <ArrowLeftRight className="h-4 w-4" />, onSelect: () => actions.onPick(pair) }, ...steps];
  if (!p.key.includes("/")) items.push({ key: "skip", label: "Убрать из заказа", hint: "Можно вернуть", icon: <X className="h-4 w-4" />, danger: true, onSelect: () => state("SKIP") });
  return items;
}
