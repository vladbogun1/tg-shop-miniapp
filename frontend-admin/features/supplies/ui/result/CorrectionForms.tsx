"use client";

/** Второй шаг исправления: как на самом деле. */
import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { Skeleton } from "@/components/ui/Skeleton";
import { useDebounced } from "@/lib/use-debounced";
import { priceDecimal, toMinor } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { QtyStepper } from "@shop/ui/primitives";
import { likeTitle, unitNow, type CorrectionCommand } from "../../model/correction";
import { amount, currencySign, typedNumber, units } from "../../model/format";
import type { Pair } from "../../model/ledger";
import type { SupplyShopCard } from "../../model/types";
import { cleanValue, VALUE_HINT } from "../../model/value";
import { useDesk } from "../../queries/desk";
import { useCosts } from "../../queries/result";
import { useSupplyList } from "../../queries/supplies";
import { Option } from "../common/Option";
import { Thing } from "../common/Thing";
import { UnitButtons } from "../receiving/CountRow";
import { GoodsSearch } from "../review/GoodsSearch";

interface Props {
  pair: Pair;
  /** Что уже ввели, если вернулись с расчёта. */
  start: CorrectionCommand | null;
  onNext(asked: CorrectionCommand): void;
}

function NumberForm({ label, now, kind, start, same, onNext }: { label: string; now: string | null; kind: "money" | "rate"; start: string; same(value: string): boolean; onNext(value: string): void }) {
  const [typed, setTyped] = useState(start);
  const value = cleanValue(kind, typed);
  const unchanged = value !== null && value !== "" && same(value);
  return (
    <form
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        if (value && !unchanged) onNext(value);
      }}
    >
      <Input
        data-autofocus
        label={label}
        inputMode="decimal"
        className="text-[16px]"
        value={typed}
        onChange={(e) => setTyped(e.target.value)}
        hint={unchanged ? "Столько и записано сейчас" : now === null ? undefined : `Сейчас ${now}`}
        error={value === null ? VALUE_HINT[kind] : undefined}
      />
      <Button type="submit" variant="accent" size="lg" className="min-h-[52px] w-full" disabled={!value || unchanged}>
        Показать, что изменится
      </Button>
    </form>
  );
}

/** Закупку вводят в той валюте, в которой её хранит поставка: у принятых раньше это юани или доллары. */
export function PurchaseForm({ pair, start, onNext }: Props) {
  const costs = useCosts();
  if (costs.isError && !costs.data) {
    return (
      <div className="flex flex-wrap items-center justify-between gap-2 text-[14px]">
        Не удалось узнать закупку
        <Button onClick={() => void costs.refetch()}>Повторить</Button>
      </div>
    );
  }
  if (!costs.data) return <Skeleton className="h-[140px] w-full" />;
  const { currency } = costs.data;
  const now = unitNow(pair, currency);
  return (
    <NumberForm
      label={`Закупка за штуку, ${currencySign(currency)}`}
      kind="money"
      now={now === null ? null : amount(now, currency)}
      start={start?.unitMinor === undefined ? "" : typedNumber(priceDecimal(start.unitMinor))}
      same={(v) => toMinor(v) === now}
      onNext={(v) => onNext({ kind: "PRICE", lineId: pair.position.id, unitMinor: toMinor(v), currency })}
    />
  );
}

export function RateForm({ pair, start, onNext }: Props) {
  const { currency, rate: now } = pair.order.money ?? { currency: null, rate: null };
  return (
    <NumberForm
      label={`Гривен за ${currencySign(currency ?? undefined)}1`}
      kind="rate"
      now={now === null ? null : typedNumber(now)}
      start={start?.rate === undefined ? "" : typedNumber(start.rate)}
      same={(v) => Number(v) === Number(now)}
      onNext={(rate) => onNext({ kind: "RATE", documentId: pair.order.id, rate })}
    />
  );
}

export function QuantityForm({ pair, start, onNext }: Props) {
  const now = pair.position.received;
  const [n, setN] = useState<number | null>(start?.units ?? null);
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-col gap-2">
        <b className="text-[15px]">Сколько приехало на самом деле?</b>
        <span className="text-[13px] text-[var(--text-muted)]">Сейчас записано {units(now)}</span>
        <UnitButtons value={n} label="приехало на самом деле" onChange={setN} />
      </div>
      <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={n === null || n === now} onClick={() => n !== null && onNext({ kind: "QTY", lineId: pair.position.id, units: n })}>
        {n === now ? "Столько и записано сейчас" : "Показать, что изменится"}
      </Button>
    </div>
  );
}

interface Wrong {
  goods: string;
  title: string;
  came: number;
}

/** Что из строки лежит на складе: часть её могли уже исправить на другой товар. */
function useCame(pair: Pair): Wrong[] {
  const costs = useCosts();
  const { card, id, received } = pair.position;
  const rows = (costs.data?.rows ?? []).filter((r) => r.lineId === id && r.goods !== null && r.came > 0);
  if (rows.length > 1) return rows.map((r) => ({ goods: r.goods ?? "", title: [r.title, r.variant].filter(Boolean).join(" · ") || "Без названия", came: r.came }));
  return card ? [{ goods: card.value, title: [card.title, card.variant].filter(Boolean).join(" · "), came: received }] : [];
}

export interface GoodsNames {
  from: string;
  to: string;
}

export function GoodsForm({ pair, onNext }: { pair: Pair; onNext(asked: CorrectionCommand, names: GoodsNames): void }) {
  const came = useCame(pair);
  const [from, setFrom] = useState<Wrong | null>(null);
  const [to, setTo] = useState<SupplyShopCard | null>(null);
  const [n, setN] = useState<number | null>(null);
  const wrong = from ?? (came.length === 1 ? came[0] : null);
  if (!wrong) {
    return (
      <div className="flex flex-col gap-2">
        <b className="text-[15px]">Что из этого записано неверно?</b>
        {came.map((c) => (
          <Option key={c.goods} title={c.title} note={units(c.came)} onClick={() => setFrom(c)} />
        ))}
      </div>
    );
  }
  const next = (card: SupplyShopCard, count: number) =>
    onNext(
      // «Все» отдельно от числа: сколько из принятых целые, точнее знает сервер.
      { kind: "GOODS", lineId: pair.position.id, goods: wrong.goods, instead: card.value, units: count >= wrong.came ? undefined : count },
      { from: wrong.title, to: [card.title, card.variant].filter(Boolean).join(" · ") },
    );
  if (!to) {
    return (
      <div className="flex flex-col gap-3">
        <b className="text-[15px]">Какой товар на самом деле?</b>
        <GoodsSearch start={likeTitle(pair.position.card?.title ?? "")} except={wrong.goods} onPick={(card) => (wrong.came > 1 ? setTo(card) : next(card, 1))} />
      </div>
    );
  }
  const count = n ?? wrong.came;
  return (
    <div className="flex flex-col gap-4">
      <Thing goods={to}>
        <span className="block">Вместо: {wrong.title}</span>
      </Thing>
      <div className="flex items-center justify-between gap-3 text-[14px]">
        <span>
          Сколько из {units(wrong.came)} на самом деле этот товар?
        </span>
        <QtyStepper min={1} max={wrong.came} value={count} onChange={setN} decreaseLabel="Меньше" increaseLabel="Больше" />
      </div>
      <Button variant="accent" size="lg" className="min-h-[52px] w-full" onClick={() => next(to, count)}>
        Показать, что изменится
      </Button>
      <Button variant="ghost" className="min-h-11" onClick={() => setTo(null)}>
        Выбрать другой
      </Button>
    </div>
  );
}

/** Куда перенести строку: только поставки, из которых что-то уже приехало. */
export function TargetForm({ onPick }: { onPick(targetId: string): void }) {
  const { view } = useDesk();
  const [text, setText] = useState("");
  const q = useDebounced(text.trim(), 300);
  const list = useSupplyList({ q, group: "ALL", supplier: null });
  const found = (list.data?.pages ?? []).flatMap((p) => p.items).filter((s) => s.id !== view.id && !s.deleted && (s.phase === "RECEIVED" || s.phase === "PARTIAL"));
  return (
    <div className="flex flex-col gap-3">
      <b className="text-[15px]">Из какой поставки эта строка?</b>
      <Input value={text} onChange={(e) => setText(e.target.value)} placeholder="Номер, название или товар" aria-label="Поиск поставки" type="search" enterKeyHint="search" className="text-[16px]" />
      {list.isError && !list.data ? (
        <div className="flex flex-wrap items-center justify-between gap-2 text-[13px]">
          Не удалось загрузить поставки
          <Button onClick={() => void list.refetch()}>Повторить</Button>
        </div>
      ) : !list.data ? (
        <Skeleton className="h-[130px] w-full" />
      ) : (
        <div className="flex flex-col gap-2">
          {found.map((s) => (
            <Option key={s.id} title={`№${s.id} · ${s.title}`} note={[s.supplier, `получено ${units(s.sums.received)}`].filter(Boolean).join(" · ")} onClick={() => onPick(s.id)} />
          ))}
          {found.length === 0 && !list.hasNextPage && <p className="py-3 text-center text-[13px] text-[var(--text-muted)]">Принятых поставок не нашли</p>}
          {list.hasNextPage && (
            <Button variant="ghost" className="min-h-11" loading={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>
              Показать ещё
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
