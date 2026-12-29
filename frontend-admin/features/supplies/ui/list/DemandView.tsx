"use client";

/** «Что заказать»: товары, которых ждут покупатели. Отмеченные становятся одной новой поставкой. */
import { Search, Truck } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { EmptyState } from "@/components/ui/EmptyState";
import { Input } from "@/components/ui/Input";
import { QueryState } from "@/components/ui/QueryState";
import { Tabs } from "@/components/ui/Tabs";
import { CsvButton, lineTitle, ReleaseButton, useDemand, type Demand } from "@/features/procurement";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { formatDayMonth } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { QtyStepper } from "@shop/ui/primitives";
import { plural, positions, units } from "../../model/format";
import { chosen, QTY_MAX, setPick, togglePick, wanted, WANTED_CHIPS, wantedCount, wantedKey, type Picked, type WantedChip } from "../../model/wanted";
import { useStartSupply } from "../../queries/start";
import { useUrlChoice } from "../../queries/use-url-param";
import { ActionBar } from "../common/ActionBar";
import { ViewHead } from "./ViewHead";

const CHIP: Record<WantedChip, string> = { ALL: "Все", TODO: "Не заказано", GOING: "Уже едет", STOCK: "Есть на складе" };
const NOTHING: Picked = new Map();

export function DemandView() {
  const demand = useDemand();
  const { busy, start } = useStartSupply();
  const [chip, setChip] = useUrlChoice("wanted", WANTED_CHIPS);
  const [words, setWords] = useState("");
  const [picked, setPicked] = useState(NOTHING);
  const rows = demand.data ?? [];
  const shown = wanted(rows, chip, words);
  const goods = chosen(rows, picked);
  return (
    <>
      <ViewHead title="Что заказать" subtitle="Товары, которых ждут покупатели" actions={rows.length > 0 && <CsvButton scope={{}} />} />
      <QueryState isLoading={demand.isLoading} isError={demand.isError && !demand.data} error={demand.error} refetch={() => void demand.refetch()} loadingLabel="Считаем, чего ждут">
        {rows.length === 0 ? (
          <EmptyState icon={Truck} title="Сейчас никто не ждёт товар" description="Когда покупатели попросят сообщить о поступлении или закажут заранее, товары появятся здесь." />
        ) : (
          <>
            <div className="mb-3">
              <Input value={words} onChange={(e) => setWords(e.target.value)} icon={<Search className="h-4 w-4" />} type="search" placeholder="Название товара" aria-label="Найти товар" className="text-[16px]" />
            </div>
            <Tabs className="mb-4" value={chip} onChange={setChip} items={WANTED_CHIPS.map((c) => ({ value: c, label: CHIP[c], count: wantedCount(rows, c) }))} />
            {shown.length === 0 ? (
              <p className="py-8 text-center text-[14px] text-[var(--text-muted)]">Таких товаров нет. Поменяйте поиск или фильтр.</p>
            ) : (
              <ul className="panel overflow-hidden">
                {shown.map((d) => (
                  <Row key={wantedKey(d)} d={d} qty={picked.get(wantedKey(d)) ?? null} onToggle={() => setPicked((p) => togglePick(p, d))} onQty={(n) => setPicked((p) => setPick(p, d, n))} />
                ))}
              </ul>
            )}
          </>
        )}
      </QueryState>
      {goods.length > 0 && (
        <ActionBar
          action="Создать поставку"
          note={
            <>
              Выбрано: {positions(goods.length)}, {units(goods.reduce((n, g) => n + g.qty, 0))} Появится черновик, закупку впишете в нём.{" "}
              <button type="button" onClick={() => setPicked(NOTHING)} className="focusable min-h-9 rounded-[var(--r-sm)] font-medium text-[var(--accent-hi)] pointer-coarse:min-h-11">
                Снять выбор
              </button>
            </>
          }
          loading={busy}
          onAction={() => start({ goods })}
        />
      )}
    </>
  );
}

function Row({ d, qty, onToggle, onQty }: { d: Demand; qty: number | null; onToggle(): void; onQty(n: number): void }) {
  const name = lineTitle(d.title, d.variantName);
  const going = d.openBatchId !== null;
  const on = qty !== null && !going;
  return (
    <li className={cn("flex flex-wrap items-center gap-x-4 gap-y-3 border-t border-[var(--line)] p-3 first:border-t-0 md:px-4", on && "bg-[var(--accent-soft)]")}>
      <div className="flex min-w-0 flex-1 basis-64 items-center gap-3">
        <Image src={d.imageUrl} alt="" size={120} className="h-14 w-14 shrink-0 rounded-[var(--r-md)] bg-white" />
        <div className="min-w-0 text-[13px] text-[var(--text-muted)]">
          <h3 className="break-words text-[15px] font-semibold leading-snug text-[var(--text)]">{name}</h3>
          <p className="tabular">
            <b className="font-semibold text-[var(--text)]">
              {plural(d.people, "ждёт", "ждут", "ждут")} {d.people} чел., {units(d.units)}
            </b>
            {d.newLast7d > 0 && ` За неделю +${d.newLast7d}`}
          </p>
          <p className="tabular">
            {money(d.priceMinor)}, на складе {d.stock}, первый ждёт с {formatDayMonth(d.firstAt)}
          </p>
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        {d.stock > 0 && <ReleaseButton rows={[d]} label={name} />}
        {going ? (
          <Link href={`/supplies/${d.openBatchId}`} className="focusable inline-flex min-h-11 items-center rounded-[var(--r-sm)] text-[14px] font-medium text-[var(--accent-hi)] hover:underline">
            Едет в поставке №{d.openBatchId}
          </Link>
        ) : (
          <>
            {on && <QtyStepper value={qty} onChange={onQty} max={QTY_MAX} decreaseLabel={`Меньше: ${name}`} increaseLabel={`Больше: ${name}`} />}
            <Button variant={on ? "ghost" : "surface"} aria-pressed={on} aria-label={on ? `Убрать из заказа: ${name}` : `Заказать: ${name}`} onClick={onToggle}>
              {on ? "Убрать" : "Заказать"}
            </Button>
          </>
        )}
      </div>
    </li>
  );
}
