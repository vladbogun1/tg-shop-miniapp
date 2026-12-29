"use client";

import { useState } from "react";
import { Skeleton } from "@/components/ui/Skeleton";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { units } from "../../model/format";
import { asksTerms, resolutionOf, type IssueDraft } from "../../model/issue";
import type { SupplyPriceChoice, SupplyPutAside, SupplyReceiptPreview, SupplyReceiptRow, SupplyShopCard } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useResolutionPreview, useResolve } from "../../queries/issues";
import { PriceBar } from "./PriceBar";

interface Props {
  box: string;
  item: SupplyPutAside;
  draft: IssueDraft;
  onTerms(): void;
  onDone(text: string): void;
}

/** Что встанет на склад, если так решить, и по какой цене это продавать. */
export function IssueCheck({ box, item, draft, onTerms, onDone }: Props) {
  const { view } = useDesk();
  const resolution = resolutionOf(box, item, draft);
  const [sent, setSent] = useState(false);
  const preview = useResolutionPreview(resolution, sent);
  if (preview.isError) {
    return (
      <div className="flex flex-col gap-3 py-4 text-[14px]">
        <p>{errorMessage(preview.error, undefined, "Не удалось рассчитать")}</p>
        <div className="flex gap-2">
          <Button onClick={() => void preview.refetch()}>Повторить</Button>
          <Button variant="ghost" onClick={onTerms}>
            Изменить
          </Button>
        </div>
      </div>
    );
  }
  const row = preview.data?.rows[0];
  if (!preview.data || !row) return <Skeleton className="h-[320px] w-full" />;
  return <Checked row={row} preview={preview.data} fetching={preview.isFetching} resolution={resolution} draft={draft} change={changeable(draft, item, view.finance)} onSent={setSent} onTerms={onTerms} onDone={onDone} />;
}

/** Что можно поправить на прошлом шаге; null — нечего. */
function changeable(draft: IssueDraft, item: SupplyPutAside, finance: boolean): string | null {
  if (draft.action === "REPLACEMENT" && finance) return "Изменить количество или доплату";
  return asksTerms(draft, item) ? "Изменить количество" : null;
}

type Agreed = SupplyPriceChoice & { minor: number };

const withPrice = (row: SupplyReceiptRow, agreed: Agreed | null): SupplyReceiptRow =>
  row.price ? { ...row, price: { ...row.price, decision: agreed && { priceMinor: agreed.minor, way: agreed.way ?? null, by: null, at: "" } } } : row;

function Checked({ row, preview, fetching, resolution, draft, change, onSent, onTerms, onDone }: { row: SupplyReceiptRow; preview: SupplyReceiptPreview; fetching: boolean; resolution: ReturnType<typeof resolutionOf>; change: string | null; onSent(sent: boolean): void } & Pick<Props, "draft" | "onTerms" | "onDone">) {
  const desk = useDesk();
  const resolve = useResolve();
  const [choice, setChoice] = useState<Agreed | null>(null);
  // Цена, закупка или остаток успели измениться — прежний ответ уже не про них.
  const agreed = choice && choice.seen === row.price?.seen ? choice : null;
  const shown = withPrice(row, agreed);
  const busy = desk.lane.acting !== null;
  const send = async () => {
    const price = agreed && { goods: agreed.goods, way: agreed.way, priceMinor: agreed.priceMinor, seen: agreed.seen };
    onSent(true);
    if (await resolve(resolution, price, preview.token)) onDone(row.accepted > 0 ? `Зачислено ${units(row.accepted)}` : "Брак записан");
    else onSent(false);
  };
  return (
    <div className="flex flex-col gap-3">
      <What row={row} replaced={draft.line?.card ?? null} />
      <Facts row={row} />
      {row.price && (
        <div className="overflow-hidden rounded-[var(--r-lg)] border border-[var(--line)]">
          <PriceBar
            row={shown}
            price={shown.price ?? row.price}
            rows={[shown]}
            busy={busy}
            onSay={(way, priceMinor, minor) => {
              setChoice({ goods: row.goods, way, priceMinor, minor, seen: row.price?.seen ?? "" });
              return Promise.resolve(true);
            }}
          />
        </div>
      )}
      <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={(row.price !== null && !agreed) || preview.token === null || fetching} loading={busy} onClick={() => void send()}>
        {row.accepted > 0 ? `Зачислить ${units(row.accepted)}` : "Записать брак"}
      </Button>
      {change && (
        <Button variant="ghost" className="min-h-11" disabled={busy} onClick={onTerms}>
          {change}
        </Button>
      )}
    </div>
  );
}

function What({ row, replaced }: { row: SupplyReceiptRow; replaced: SupplyShopCard | null }) {
  return (
    <div className="flex items-start gap-3">
      <Image imageKey={row.picture} alt="" size={200} className="h-20 w-20 shrink-0 rounded-[var(--r-md)]" />
      <div className="min-w-0">
        <b className="block break-words text-[15px] leading-snug">{row.title ?? "Товар удалён из каталога"}</b>
        {row.variant && <span className="block text-[13px] text-[var(--text-muted)]">{row.variant}</span>}
        {replaced && <span className="mt-1 block text-[13px] text-[#F6B84B]">Вместо: {[replaced.title, replaced.variant].filter(Boolean).join(" · ")}</span>}
      </div>
    </div>
  );
}

function Facts({ row }: { row: SupplyReceiptRow }) {
  const facts: [string, string][] = [["На складе", row.stockBefore === row.stockAfter ? String(row.stockAfter) : `${row.stockBefore} → ${row.stockAfter}`]];
  if (row.accepted > 0) facts.push(["Свободно для продажи", String(row.free)]);
  if (row.damaged > 0) facts.push(["Брак", units(row.damaged)]);
  if (row.heldPeople > 0) facts.push(["В бронь", units(row.heldQty)]);
  if (row.notified > 0) facts.push(["Сообщений покупателям", String(row.notified)]);
  if (row.price?.unitMinor === 0) facts.push(["Закупка", money(0)]);
  facts.push(["На сайте", row.shown ? "Виден" : "Скрыт"]);
  return (
    <dl className="panel divide-y divide-[var(--line)] px-3 text-[13px]">
      {facts.map(([name, value]) => (
        <div key={name} className="flex items-baseline justify-between gap-3 py-2">
          <dt className="text-[var(--text-muted)]">{name}</dt>
          <dd className="tabular font-semibold">{value}</dd>
        </div>
      ))}
    </dl>
  );
}
