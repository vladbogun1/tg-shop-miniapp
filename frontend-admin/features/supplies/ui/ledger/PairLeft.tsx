"use client";

import { ZoomIn } from "lucide-react";
import { cn } from "@/lib/cn";
import { currencySign, ordinal } from "../../model/format";
import { paidFor } from "../../model/correction";
import type { Pair } from "../../model/ledger";
import { unitText } from "../../model/costs";
import type { SupplyPosition } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useSoldLine } from "../../queries/result";
import { EditableValue } from "./EditableValue";
import { OriginalCrop } from "./OriginalCrop";
import type { PairActions } from "./pair-actions";

const LEFT = "col-start-1 min-w-0 pl-2.5 pr-1 text-[#232326] md:pl-4 md:pr-3";

/** У поставщика: кусок скрина и то, что с него прочитано. */
export function LeftSide({ pair, actions }: { pair: Pair; actions: PairActions }) {
  const { view } = useDesk();
  const p = pair.position;
  const place = p.places[0];
  return (
    <>
      <button
        type="button"
        disabled={!place || !view.finance}
        onClick={() => actions.onOriginal(pair)}
        className={cn(LEFT, "row-start-1 flex min-h-[42px] items-center justify-between gap-1 text-left font-display text-[12px] font-semibold text-[#6E6C70]")}
      >
        <span>
          {ordinal(pair.no)} · {pair.picture ? `Скрин ${pair.picture}` : "Вписано вручную"}
        </span>
        {place && view.finance && <ZoomIn className="h-4 w-4 shrink-0" aria-hidden />}
      </button>
      <div className={cn(LEFT, "row-start-2 flex flex-col gap-2")}>
        {place && (
          <button type="button" disabled={!view.finance} aria-label="Открыть скрин" onClick={() => actions.onOriginal(pair)} className="focusable flex w-full items-center rounded-[var(--r-md)] pointer-coarse:min-h-11">
            <OriginalCrop view={view} place={place} />
          </button>
        )}
        <Named pair={pair} />
      </div>
      <div className={cn(LEFT, "row-start-3 pb-1 pt-2 text-[13px] leading-snug md:text-[14px]")}>
        {pair.state === "asked" && p.variant ? <mark className="rounded bg-[#FFE4AD] px-1.5 py-0.5 font-bold text-[#673D00]">{p.variantRu ?? p.variant}</mark> : (p.variantRu ?? p.variant)}
      </div>
      <Bought pair={pair} />
    </>
  );
}

function Named({ pair }: { pair: Pair }) {
  const { title, titleRu, link } = pair.position;
  // У перенесённых из старого раздела названия поставщика не было никогда.
  const unnamed = link === "LEGACY" ? "Название у поставщика не сохранилось" : "Название не прочиталось";
  return (
    <div className="min-w-0">
      <b className="block break-words text-[13px] font-semibold leading-[1.32] md:text-[15px]">{titleRu ?? title ?? unnamed}</b>
      {titleRu && title && title !== titleRu && (
        <span lang="zh-CN" className="mt-1 block break-words text-[12px] leading-snug text-[#6D6D73]">
          {title}
        </span>
      )}
    </div>
  );
}

/** Сколько и почём куплено. У части разделённой строки числа меняют только у целой. */
function Bought({ pair }: { pair: Pair }) {
  const { view } = useDesk();
  const p = pair.position;
  const currency = pair.order.fields.CURRENCY ?? pair.order.money?.currency ?? undefined;
  const paid = paidFor(pair);
  const readOnly = p.key.includes("/") || pair.state === "off";
  return (
    <>
      <div className={cn(LEFT, "row-start-4 flex min-h-12 flex-wrap items-center gap-x-1.5 font-display text-[15px] font-bold md:text-[16px]")}>
        <EditableValue field="QTY" target={p.id} server={p.fields.QTY} kind="count" label="Количество" empty="?" readOnly={readOnly} />
        {view.finance ? (
          <>
            <span className="text-[#6D6D73]">×</span>
            <EditableValue field="UNIT" target={p.id} server={p.fields.UNIT} kind="money" sign={currencySign(currency)} label="Цена закупки" empty="?" readOnly={readOnly} />
          </>
        ) : (
          <span>шт.</span>
        )}
      </div>
      <div className={cn(LEFT, "row-start-5 pb-3 text-[12px] leading-snug text-[#6D6D73]")}>
        {paid && (
          <>
            {paid.corrected && "После исправления "}
            {paid.text}
            {!paid.corrected && p.price && p.price.discountMinor > 0 && " со скидкой"}
          </>
        )}
        <Cost position={p} />
      </div>
    </>
  );
}

/** Полная цена штуки: закупка вместе с долей доставки и других расходов. */
function Cost({ position }: { position: SupplyPosition }) {
  const line = useSoldLine(position);
  return line && <b className="tabular block font-semibold text-[#232326]">{unitText(line)}</b>;
}
