"use client";

/** «Закупка старых остатков»: товар, купленный до появления поставок. Без его закупки прибыль с продаж не посчитать. */
import { Check, Lock, Scale, Search } from "lucide-react";
import { useState, type FormEvent } from "react";
import { EmptyState } from "@/components/ui/EmptyState";
import { Input } from "@/components/ui/Input";
import { QueryState } from "@/components/ui/QueryState";
import { Tabs } from "@/components/ui/Tabs";
import { useFinanceAccess, type Reconcile } from "@/features/procurement";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { useUnsavedGuard } from "@/lib/use-unsaved-guard";
import { money } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { positions, units } from "../../model/format";
import { fieldOf, newUnit, OLD_CHIPS, OLD_MAX, oldKey, oldName, oldPrices, oldRows, overPrice, typeIn, type OldChip, type Typed } from "../../model/old-stock";
import type { SupplyOldGoods } from "../../model/types";
import { VALUE_HINT } from "../../model/value";
import { useAlignLots, useOldStock } from "../../queries/old-stock";
import { useUrlChoice } from "../../queries/use-url-param";
import { ActionBar } from "../common/ActionBar";
import { OldPricesSheet } from "./OldPricesSheet";
import { ViewHead } from "./ViewHead";

const CHIP: Record<OldChip, string> = { MISSING: "Без закупки", ALL: "Все" };
const NOTHING: Typed = new Map();
const SHOWN_DETAILS = 20;

export function OpeningLotsView() {
  const finance = useFinanceAccess();
  const stock = useOldStock(finance);
  const [chip, setChip] = useUrlChoice("cost", OLD_CHIPS);
  const [words, setWords] = useState("");
  const [typed, setTyped] = useState(NOTHING);
  const [asking, setAsking] = useState(false);
  const all = stock.data ?? [];
  const rows = oldRows(all, chip, words);
  const { prices, bad } = oldPrices(all, typed);
  useUnsavedGuard(prices.length + bad > 0);
  if (!finance) return <NoFinance />;
  return (
    <>
      <ViewHead title="Закупка старых остатков" subtitle="Товары, купленные до появления поставок. Впишите, во сколько обошлась одна штука" actions={<Align />} />
      <QueryState isLoading={stock.isLoading} isError={stock.isError && !stock.data} error={stock.error} refetch={() => void stock.refetch()} loadingLabel="Загружаем остатки">
        <div className="mb-3">
          <Input value={words} onChange={(e) => setWords(e.target.value)} icon={<Search className="h-4 w-4" />} type="search" placeholder="Название товара" aria-label="Найти товар" className="text-[16px]" />
        </div>
        <Tabs className="mb-4" value={chip} onChange={setChip} items={OLD_CHIPS.map((c) => ({ value: c, label: CHIP[c], count: oldRows(all, c, "").length }))} />
        {rows.length === 0 && <Empty searching={words.trim() !== ""} missing={chip === "MISSING"} />}
        {rows.length > 1 && words.trim() !== "" && <ForAll rows={rows} onFill={(text) => setTyped((t) => typeIn(t, rows, text))} />}
        <Goods rows={rows.filter((g) => !g.archived)} typed={typed} onType={(g, text) => setTyped((t) => typeIn(t, [g], text))} />
        <Goods title="В архиве" rows={rows.filter((g) => g.archived)} typed={typed} onType={(g, text) => setTyped((t) => typeIn(t, [g], text))} />
      </QueryState>
      {prices.length + bad > 0 && (
        <ActionBar
          action="Проверить и записать"
          disabled={bad > 0 || prices.length > OLD_MAX}
          note={
            <>
              {note(prices.length, bad)}{" "}
              <button type="button" onClick={() => setTyped(NOTHING)} className="focusable min-h-9 rounded-[var(--r-sm)] font-medium text-[var(--accent-hi)] pointer-coarse:min-h-11">
                Убрать вписанное
              </button>
            </>
          }
          onAction={() => setAsking(true)}
        />
      )}
      {asking && prices.length > 0 && (
        <OldPricesSheet
          prices={prices}
          over={all.filter((g) => overNew(g, typed)).length}
          onClose={() => setAsking(false)}
          onDone={() => {
            setAsking(false);
            setTyped(NOTHING);
          }}
        />
      )}
    </>
  );
}

function note(ready: number, bad: number): string {
  if (bad > 0) return `Не получается прочитать цену: ${positions(bad)}. Исправьте отмеченные поля.`;
  if (ready > OLD_MAX) return `За один раз можно записать ${OLD_MAX} позиций, вписано ${ready}.`;
  return `Вписано: ${positions(ready)}. Пока не записано.`;
}

function overNew(g: SupplyOldGoods, typed: Typed): boolean {
  const unit = newUnit(g, typed);
  return typeof unit === "number" && overPrice(g, unit);
}

/** Enter ведёт в следующее поле списка: цены вписывают подряд, глядя в накладную. */
function nextField(e: FormEvent<HTMLFormElement>) {
  e.preventDefault();
  const fields = Array.from(e.currentTarget.querySelectorAll("input"));
  const at = fields.findIndex((f) => f === document.activeElement);
  const next = fields[at + 1];
  if (next) {
    next.focus();
    next.select();
  } else fields[at]?.blur();
}

function Goods({ title, rows, typed, onType }: { title?: string; rows: SupplyOldGoods[]; typed: Typed; onType(g: SupplyOldGoods, text: string): void }) {
  if (rows.length === 0) return null;
  return (
    <form onSubmit={nextField} className="mb-6" aria-label={title ?? "Товары"}>
      {title && <h2 className="mb-2 text-[16px] font-semibold">{title}</h2>}
      <ul className="panel overflow-hidden">
        {rows.map((g) => (
          <Row key={oldKey(g)} g={g} typed={typed} onType={(text) => onType(g, text)} />
        ))}
      </ul>
      <button type="submit" hidden aria-hidden tabIndex={-1} />
    </form>
  );
}

function Row({ g, typed, onType }: { g: SupplyOldGoods; typed: Typed; onType(text: string): void }) {
  const unit = newUnit(g, typed);
  const name = oldName(g);
  return (
    <li className="flex flex-wrap items-start gap-x-4 gap-y-3 border-t border-[var(--line)] p-3 first:border-t-0 md:px-4">
      <div className="flex min-w-0 flex-1 basis-60 items-center gap-3">
        <Image src={g.picture} alt="" size={120} className="h-14 w-14 shrink-0 rounded-[var(--r-md)] bg-white" />
        <div className="min-w-0 text-[13px] text-[var(--text-muted)]">
          <h3 className="break-words text-[15px] font-semibold leading-snug text-[var(--text)]">{name}</h3>
          <p className="tabular">
            На складе {units(g.units)}
            {g.gone > 0 && ` Уже ушло ${units(g.gone)}`}
          </p>
          <p className="tabular">Продаём за {money(g.priceMinor)}</p>
        </div>
      </div>
      <div className="w-full sm:w-56">
        <Input
          value={fieldOf(g, typed)}
          onChange={(e) => onType(e.target.value)}
          inputMode="decimal"
          enterKeyHint="next"
          autoComplete="off"
          placeholder="Закупка за штуку"
          aria-label={`Закупка за штуку: ${name}`}
          aria-invalid={unit === "BAD"}
          className="tabular text-[16px]"
          rightSlot={<span className="text-[14px] text-[var(--text-muted)]">₴</span>}
          error={unit === "BAD" ? VALUE_HINT.money : undefined}
        />
        <Said g={g} unit={unit} />
      </div>
    </li>
  );
}

/** Что значит вписанное: так заметнее лишний ноль или цена за всю партию. */
function Said({ g, unit }: { g: SupplyOldGoods; unit: ReturnType<typeof newUnit> }) {
  if (unit === undefined || unit === "BAD") return null;
  const over = overPrice(g, unit);
  return (
    <p className={cn("tabular mt-1.5 text-[12px]", over ? "text-[#F6B84B]" : "text-[var(--text-muted)]")}>
      {unit === null ? "Закупка станет неизвестной" : over ? "Не ниже цены продажи" : `С каждой останется ${money(g.priceMinor - unit)}`}
    </p>
  );
}

/** Одинаковую закупку найденных товаров вписывают один раз; в строках её видно и можно поправить. */
function ForAll({ rows, onFill }: { rows: SupplyOldGoods[]; onFill(text: string): void }) {
  const [text, setText] = useState("");
  return (
    <form
      className="mb-3 flex flex-wrap items-center gap-2"
      onSubmit={(e) => {
        e.preventDefault();
        if (text.trim()) onFill(text);
      }}
    >
      <div className="min-w-0 flex-1 basis-44 sm:max-w-56">
        <Input value={text} onChange={(e) => setText(e.target.value)} inputMode="decimal" autoComplete="off" placeholder="Одна цена для всех" aria-label="Одна закупка для найденных" className="tabular text-[16px]" />
      </div>
      <Button type="submit" disabled={!text.trim()}>
        Вписать в найденные ({rows.length})
      </Button>
    </form>
  );
}

function Empty({ searching, missing }: { searching: boolean; missing: boolean }) {
  if (searching) return <p className="py-8 text-center text-[14px] text-[var(--text-muted)]">Таких товаров нет. Поменяйте поиск или фильтр.</p>;
  return <EmptyState icon={Check} title={missing ? "Закупка известна у всех старых остатков" : "Старых остатков нет"} />;
}

function NoFinance() {
  return (
    <>
      <ViewHead title="Закупка старых остатков" subtitle="Товары, купленные до появления поставок" />
      <EmptyState icon={Lock} title="Нужен доступ к финансам" description="Закупку видят и меняют админы с правом «Финансы»." />
    </>
  );
}

function Align() {
  const align = useAlignLots();
  const [done, setDone] = useState<Reconcile | null>(null);
  return (
    <>
      <Button icon={<Scale className="h-4 w-4" />} loading={align.isPending} onClick={() => align.mutate(undefined, { onSuccess: setDone })}>
        Сверить партии со складом
      </Button>
      {done && (
        <div role="status" className="w-full text-[13px] text-[var(--text-muted)]">
          Проверено товаров: {done.keys}, исправлено: {done.fixed}
          {done.details.length > 0 && (
            <ul className="mt-1 list-disc pl-5">
              {done.details.slice(0, SHOWN_DETAILS).map((d) => (
                <li key={d} className="break-words">
                  {d}
                </li>
              ))}
              {done.details.length > SHOWN_DETAILS && <li>и ещё {done.details.length - SHOWN_DETAILS}</li>}
            </ul>
          )}
        </div>
      )}
    </>
  );
}
