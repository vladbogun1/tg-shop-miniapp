"use client";

/** Последний шаг исправления: было → станет, кого это заденет, цена продажи, причина. */
import { useState } from "react";
import { Skeleton } from "@/components/ui/Skeleton";
import { Textarea } from "@/components/ui/Textarea";
import { cn } from "@/lib/cn";
import { ApiError, errorMessage } from "@shop/core/errors";
import { money } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { toast } from "@shop/ui/toast";
import { changeText, correctionWarnings, CORRECTION_REASONS, isReassigning, jump, refusalOf, touched, withSold, type Correcting, type Refusal, type SoldAnswers } from "../../model/correction";
import { units } from "../../model/format";
import type { Pair } from "../../model/ledger";
import type { SupplyCorrectedRow, SupplyCorrectedSale, SupplyCorrectionPreview, SupplyPriceChoice, SupplyReceiptPrice, SupplyReceiptRow } from "../../model/types";
import { useCorrect, useCorrectionPreview } from "../../queries/corrections";
import { useDesk } from "../../queries/desk";
import { useSales } from "../../queries/result";
import { SumRow } from "../common/SumRow";
import { PriceBar } from "../receiving/PriceBar";
import type { GoodsNames } from "./CorrectionForms";

const REASON_MAX = 500;
const ORDER_SHOWN = 8;

interface Props {
  pair: Pair;
  asked: Correcting;
  /** Названия для «Не тот товар». */
  names: GoodsNames | null;
  onAsk(asked: Correcting): void;
  onDone(): void;
}

export function CorrectionCheck({ pair, asked, names, onAsk, onDone }: Props) {
  const { view } = useDesk();
  const [sent, setSent] = useState(false);
  const preview = useCorrectionPreview(asked, sent);
  if (preview.isError && !sent) {
    const e = preview.error;
    if (!(e instanceof ApiError) || e.status === 0 || e.status >= 500) {
      return (
        <div className="flex flex-wrap items-center justify-between gap-2 text-[14px]">
          <span role="alert">{errorMessage(e, undefined, "Не удалось рассчитать")}</span>
          <Button onClick={() => void preview.refetch()}>Повторить</Button>
        </div>
      );
    }
    return <Refused refusal={refusalOf(e, asked.kind ?? "GOODS", pair.position.received, view.finance)} asked={asked} names={names} lineId={pair.position.id} onAsk={onAsk} />;
  }
  if (!preview.data) return <Skeleton className="h-[280px] w-full" />;
  return <Seen pair={pair} asked={asked} names={names} preview={preview.data} fetching={preview.isFetching} onSent={setSent} onDone={onDone} />;
}

/** Так нельзя — но сразу видно, как можно. */
function Refused({ refusal, asked, names, lineId, onAsk }: { refusal: Refusal; asked: Correcting; names: GoodsNames | null; lineId: string; onAsk(asked: Correcting): void }) {
  const { possible, orders, text } = refusal;
  const command = isReassigning(asked) ? null : asked;
  return (
    <div className="flex flex-col gap-4 text-[14px] leading-snug">
      <p role="alert" className="rounded-[var(--r-lg)] border border-[#77542A] bg-[#2A211A] p-3">
        {text}
      </p>
      {command && names && orders.length > 0 && <SoldQuestion key={orders.join()} orders={orders} names={names} lineId={lineId} onSay={(sold) => onAsk(withSold(command, sold))} />}
      {command && possible !== null && (
        <Button variant="surface" size="lg" className="min-h-[52px] w-full" onClick={() => onAsk({ ...command, units: possible })}>
          {command.kind === "QTY" ? `Поставить ${units(possible)}` : `Заменить только ${units(possible)}`}
        </Button>
      )}
    </div>
  );
}

/** Проданное не переставляется само: про каждый заказ отвечает человек. */
function SoldQuestion({ orders, names, lineId, onSay }: { orders: string[]; names: GoodsNames; lineId: string; onSay(sold: SoldAnswers): void }) {
  const sales = useSales().data?.sales ?? [];
  const [said, setSaid] = useState<SoldAnswers>({});
  return (
    <>
      <ul className="flex flex-col gap-3">
        {orders.map((id) => {
          const n = sales.filter((s) => s.orderId === id && s.lineId === lineId).reduce((sum, s) => sum + s.units, 0);
          return (
            <li key={id} className="panel p-3">
              <a href={`/orders/${id}`} target="_blank" rel="noreferrer" className="focusable font-semibold underline decoration-dotted underline-offset-4">
                Заказ #{id.slice(0, ORDER_SHOWN)}
              </a>
              {n > 0 && <span className="text-[var(--text-muted)]"> · {units(n)} из этой строки</span>}
              <div role="group" aria-label={`Что получил покупатель, заказ ${id.slice(0, ORDER_SHOWN)}`} className="mt-2 grid gap-2 sm:grid-cols-2">
                {[
                  { corrected: true, name: names.to },
                  { corrected: false, name: names.from },
                ].map((o) => (
                  <button
                    key={String(o.corrected)}
                    type="button"
                    aria-pressed={said[id] === o.corrected}
                    onClick={() => setSaid({ ...said, [id]: o.corrected })}
                    className={cn(
                      "focusable min-h-12 rounded-[var(--r-md)] border px-3 py-2 text-left",
                      said[id] === o.corrected ? "border-[#54D98A] bg-[#1D3527]" : "border-[var(--line-strong)] bg-[var(--surface-2)] hover:bg-[var(--surface-hover)]",
                    )}
                  >
                    {o.name}
                  </button>
                ))}
              </div>
            </li>
          );
        })}
      </ul>
      <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={orders.some((id) => said[id] === undefined)} onClick={() => onSay(said)}>
        Показать, что изменится
      </Button>
    </>
  );
}

/** На какой товар встанут штуки и в какой валюте показать закупку. */
function subject(pair: Pair, asked: Correcting, names: GoodsNames | null): { goods: string; title: string | null; currency: string | null } {
  const { card } = pair.position;
  const command = isReassigning(asked) ? null : asked;
  return { goods: command?.instead ?? card?.value ?? "", title: names?.to ?? card?.title ?? null, currency: command?.currency ?? null };
}

type Agreed = SupplyPriceChoice & { minor: number };

function Seen({ pair, asked, names, preview, fetching, onSent, onDone }: { pair: Pair; asked: Correcting; names: GoodsNames | null; preview: SupplyCorrectionPreview; fetching: boolean; onSent(sent: boolean): void; onDone(): void }) {
  const { busy, apply } = useCorrect();
  const { goods, title, currency } = subject(pair, asked, names);
  const [reason, setReason] = useState("");
  const [choice, setChoice] = useState<Agreed | null>(null);
  const kind = asked.kind ?? "GOODS";
  const { token } = preview;
  // Цена, закупка или остаток успели измениться — прежний ответ уже не про них.
  const agreed = choice && choice.seen === preview.price?.seen ? choice : null;
  if (token === null) return <p className="py-3 text-[14px] leading-snug">Менять нечего: так уже записано, а проданное останется в заказах как есть.</p>;

  const send = async () => {
    onSent(true);
    const price = agreed && { goods: agreed.goods, way: agreed.way, priceMinor: agreed.priceMinor, seen: agreed.seen };
    if (await apply(asked, reason.trim(), price, token)) {
      toast.success("Исправлено. Старое значение есть в истории");
      onDone();
    } else onSent(false);
  };
  return (
    <div className="flex flex-col gap-4 text-[14px] leading-snug">
      <Change preview={preview} kind={kind} currency={currency} stale={fetching} />
      <Warnings jumped={jump(kind, preview, currency)} codes={preview.warnings} />
      {preview.price && <Price goods={goods} title={title} price={preview.price} agreed={agreed} busy={busy} onAgree={setChoice} />}
      <Why kind={kind} value={reason} onChange={setReason} />
      <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={fetching || reason.trim() === "" || (preview.price !== null && !agreed)} loading={busy} onClick={() => void send()}>
        Применить исправление
      </Button>
    </div>
  );
}

function Change({ preview: p, kind, currency, stale }: { preview: SupplyCorrectionPreview; kind: NonNullable<Correcting["kind"]>; currency: string | null; stale: boolean }) {
  const about = touched(p);
  const profit = p.sold > 0 && p.profitAfterMinor !== null && p.profitBeforeMinor !== p.profitAfterMinor;
  return (
    <section aria-label="Что изменится" aria-busy={stale} className={cn("panel px-3 py-2 transition-opacity", stale && "opacity-60")}>
      <div className="grid grid-cols-2 gap-3 py-2">
        <Side label="Было" value={changeText(kind, p.was, currency)} />
        <Side label="Станет" value={changeText(kind, p.became, currency)} strong />
      </div>
      <dl className="border-t border-[var(--line)]">
        {p.rows.map((r) => (
          <Row key={`${r.lineId}-${r.goods ?? ""}`} row={r} />
        ))}
        {profit && (
          <SumRow label="Прибыль с проданных" strong>
            {fromTo(money(p.profitBeforeMinor), money(p.profitAfterMinor))}
          </SumRow>
        )}
      </dl>
      {p.sales.length > 0 && (
        <details className="border-t border-[var(--line)] text-[13px]">
          <summary className="focusable flex min-h-11 cursor-pointer items-center">Заказы, где изменится прибыль: {p.sales.length}</summary>
          <dl className="pb-1">
            {p.sales.map((s) => (
              <Sale key={s.orderId} sale={s} />
            ))}
          </dl>
        </details>
      )}
      <p className="border-t border-[var(--line)] py-2 text-[13px] text-[var(--text-muted)]">
        {about && `${about}. `}Сами заказы и оплаченные деньги не изменятся.
      </p>
    </section>
  );
}

function Side({ label, value, strong }: { label: string; value: string; strong?: boolean }) {
  return (
    <div className="min-w-0">
      <span className="block text-[12px] text-[var(--text-muted)]">{label}</span>
      <b className={cn("tabular block break-words text-[15px]", !strong && "font-normal text-[var(--text-muted)]")}>{value}</b>
    </div>
  );
}

const fromTo = (before: string, after: string) => (before === after ? after : `${before} → ${after}`);
const cost = (minor: number | null) => (minor === null ? "—" : money(minor));

function Row({ row: r }: { row: SupplyCorrectedRow }) {
  const priced = r.unitBefore !== r.unitAfter && r.unitAfter !== null;
  // Перевод старой поставки в гривну сдвигает сумму строки на копейки, а цену штуки — нет.
  const rounded = !priced && r.cameBefore === r.cameAfter && r.purchaseBefore !== null && r.purchaseAfter !== null;
  return (
    <SumRow
      label={
        <>
          <span className="block break-words text-[var(--text)]">{r.title ?? "Без названия"}</span>
          {r.variant && <span className="block text-[12px]">{r.variant}</span>}
        </>
      }
    >
      {r.cameBefore !== r.cameAfter && <span className="block">{fromTo(units(r.cameBefore), units(r.cameAfter))}</span>}
      {priced && <span className="block text-[13px]">за штуку {r.unitBefore === null ? cost(r.unitAfter) : fromTo(cost(r.unitBefore), cost(r.unitAfter))}</span>}
      {rounded && <span className="block text-[13px]">за все {fromTo(cost(r.purchaseBefore), cost(r.purchaseAfter))}</span>}
    </SumRow>
  );
}

function Sale({ sale: s }: { sale: SupplyCorrectedSale }) {
  return (
    <SumRow label={`#${s.orderId.slice(0, ORDER_SHOWN)}`}>
      {s.unitsBefore !== s.unitsAfter && <span className="block">{fromTo(units(s.unitsBefore), units(s.unitsAfter))}</span>}
      {fromTo(cost(s.profitBefore), cost(s.profitAfter))}
    </SumRow>
  );
}

function Warnings({ jumped, codes }: { jumped: string | null; codes: readonly string[] }) {
  const list = [...(jumped ? [jumped] : []), ...correctionWarnings(codes)];
  if (list.length === 0) return null;
  return (
    <ul className="flex flex-col gap-1 rounded-[var(--r-lg)] border border-[#77542A] bg-[#2A211A] p-3 text-[13px]">
      {list.map((w) => (
        <li key={w}>{w}</li>
      ))}
    </ul>
  );
}

/** На полку встанет то, чего там не было: за сколько продавать, решает человек. */
function Price({ goods, title, price, agreed, busy, onAgree }: { goods: string; title: string | null; price: SupplyReceiptPrice; agreed: Agreed | null; busy: boolean; onAgree(choice: Agreed): void }) {
  const decision = agreed && { priceMinor: agreed.minor, way: agreed.way ?? null, by: null, at: "" };
  const row: SupplyReceiptRow = {
    goods,
    title,
    variant: null,
    picture: null,
    shown: false,
    state: "READY",
    counted: null,
    accepted: 0,
    damaged: 0,
    putAside: 0,
    waiting: 0,
    stockBefore: 0,
    stockAfter: 0,
    heldPeople: 0,
    heldQty: 0,
    notified: 0,
    free: 0,
    price: { ...price, decision },
  };
  return (
    <div className="overflow-hidden rounded-[var(--r-lg)] border border-[var(--line)]">
      <PriceBar
        row={row}
        price={{ ...price, decision }}
        rows={[row]}
        busy={busy}
        onSay={(way, priceMinor, minor) => {
          onAgree({ goods, way, priceMinor, minor, seen: price.seen });
          return Promise.resolve(true);
        }}
      />
    </div>
  );
}

function Why({ kind, value, onChange }: { kind: NonNullable<Correcting["kind"]>; value: string; onChange(value: string): void }) {
  return (
    <div className="flex flex-col gap-2">
      <div role="group" aria-label="Частые причины" className="flex flex-wrap gap-2">
        {CORRECTION_REASONS[kind].map((r) => (
          <button
            key={r}
            type="button"
            aria-pressed={value === r}
            onClick={() => onChange(r)}
            className={cn("focusable min-h-11 rounded-[var(--r-md)] border bg-[var(--surface-2)] px-3 py-2 text-left hover:bg-[var(--surface-hover)]", value === r ? "border-[var(--accent)]" : "border-[var(--line-strong)]")}
          >
            {r}
          </button>
        ))}
      </div>
      <Textarea label="Причина" rows={2} maxLength={REASON_MAX} className="text-[16px]" value={value} onChange={(e) => onChange(e.target.value)} />
    </div>
  );
}
