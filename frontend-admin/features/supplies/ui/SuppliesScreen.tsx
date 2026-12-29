"use client";

/** Все поставки: сверху то, что ждёт человека, ниже остальное по месяцам. */
import { Coins, PackageSearch, Plus, Search, ShoppingCart, Store } from "lucide-react";
import { useRouter } from "next/navigation";
import { Suspense, useEffect, useState } from "react";
import { PageHeader } from "@/components/layout/PageHeader";
import { EmptyState } from "@/components/ui/EmptyState";
import { Input } from "@/components/ui/Input";
import { QueryState } from "@/components/ui/QueryState";
import { Select } from "@/components/ui/Select";
import { Tabs } from "@/components/ui/Tabs";
import { useFinanceAccess } from "@/features/procurement";
import { cn } from "@/lib/cn";
import { useDebounced } from "@/lib/use-debounced";
import { Button } from "@shop/ui/admin-button";
import { sections, type Section } from "../model/list";
import type { SupplyGroup, SupplyPage } from "../model/types";
import { useSuppliersQuery, useSupplyList } from "../queries/supplies";
import { useUrlChoice, useUrlValue } from "../queries/use-url-param";
import { DemandView } from "./list/DemandView";
import { OpeningLotsView } from "./list/OpeningLotsView";
import { SuppliersView } from "./list/SuppliersView";
import { TableButton } from "./list/TableButton";
import { COLUMNS, SupplyRow } from "./list/SupplyRow";

const GROUPS: readonly SupplyGroup[] = ["ALL", "WAITING", "ON_THE_WAY", "RECEIVED", "OFF"];
const VIEWS = ["list", "demand", "suppliers", "opening"] as const;
const EVERY = "";
const TYPING_PAUSE = 300;

export function SuppliesScreen() {
  return (
    <Suspense fallback={null}>
      <View />
    </Suspense>
  );
}

function View() {
  const [view] = useUrlChoice("view", VIEWS);
  if (view === "demand") return <DemandView />;
  if (view === "suppliers") return <SuppliersView />;
  if (view === "opening") return <OpeningLotsView />;
  return <List />;
}

function List() {
  const router = useRouter();
  const finance = useFinanceAccess();
  const [group, setGroup] = useUrlChoice("task", GROUPS);
  const [supplier, setSupplier] = useUrlValue("supplier");
  const [saved, setSaved] = useUrlValue("q");
  const [text, setText] = useState(saved);
  const q = useDebounced(text.trim(), TYPING_PAUSE);
  useEffect(() => setSaved(q), [q, setSaved]);
  const filter = { q, group, supplier: /^\d+$/.test(supplier) ? Number(supplier) : null };
  const list = useSupplyList(filter);
  const pages = list.data?.pages ?? [];
  const reset = () => {
    setText("");
    setSupplier(EVERY);
    setGroup("ALL");
  };
  return (
    <>
      <PageHeader
        title="Поставки"
        subtitle="Заказы, приёмка и расходы магазина"
        actions={
          <>
            <Button variant="accent" icon={<Plus className="h-4 w-4" />} onClick={() => router.push("/supplies/new")}>
              Добавить поставку
            </Button>
            <Button icon={<ShoppingCart className="h-4 w-4" />} onClick={() => router.push("/supplies?view=demand")}>
              Что заказать
            </Button>
            <Button icon={<Store className="h-4 w-4" />} onClick={() => router.push("/supplies?view=suppliers")}>
              Поставщики
            </Button>
            {finance && (
              <Button icon={<Coins className="h-4 w-4" />} onClick={() => router.push("/supplies?view=opening")}>
                Старые остатки
              </Button>
            )}
          </>
        }
      />
      <div className="mb-3 flex flex-col gap-2 sm:flex-row">
        <div className="min-w-0 flex-1">
          <Input value={text} onChange={(e) => setText(e.target.value)} icon={<Search className="h-4 w-4" />} type="search" placeholder="Номер, товар или поставщик" aria-label="Найти поставку" className="text-[16px]" />
        </div>
        <div className="flex gap-2">
          <Suppliers value={supplier} onChange={setSupplier} />
          <TableButton filter={filter} />
        </div>
      </div>
      <Groups value={group} onChange={setGroup} tabs={pages[0]?.tabs ?? null} />
      <QueryState isLoading={list.isLoading} isError={list.isError && !list.data} error={list.error} refetch={() => void list.refetch()} loadingLabel="Загружаем поставки">
        <Sections found={sections(pages)} filtered={q !== "" || supplier !== EVERY || group !== "ALL"} onReset={reset} />
        {list.hasNextPage && (
          <Button className="mx-auto mt-4 flex" loading={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>
            Показать ещё
          </Button>
        )}
      </QueryState>
    </>
  );
}

function Groups({ value, onChange, tabs }: { value: SupplyGroup; onChange(g: SupplyGroup): void; tabs: SupplyPage["tabs"] }) {
  return (
    <Tabs
      className="mb-4"
      value={value}
      onChange={onChange}
      items={[
        { value: "ALL", label: "Все", count: tabs?.all },
        { value: "WAITING", label: "Нужно решить", count: tabs?.waiting },
        { value: "ON_THE_WAY", label: "Едут", count: tabs?.onTheWay },
        { value: "RECEIVED", label: "Получены", count: tabs?.received },
        { value: "OFF", label: "Отменённые", count: tabs?.off },
      ]}
    />
  );
}

function Suppliers({ value, onChange }: { value: string; onChange(v: string): void }) {
  const suppliers = useSuppliersQuery();
  if (!suppliers.data || suppliers.data.length < 2) return null;
  return <Select className="min-w-0 flex-1 sm:w-60 sm:flex-none" value={value} onChange={onChange} options={[{ value: EVERY, label: "Все поставщики" }, ...suppliers.data.map((s) => ({ value: String(s.id), label: s.name }))]} />;
}

function Sections({ found, filtered, onReset }: { found: Section[]; filtered: boolean; onReset(): void }) {
  if (found.length === 0) {
    return filtered ? (
      <EmptyState icon={PackageSearch} title="Таких поставок нет" description="Проверьте номер или уберите фильтры." action={<Button onClick={onReset}>Сбросить фильтры</Button>} />
    ) : (
      <EmptyState icon={PackageSearch} title="Поставок пока нет" description="Добавьте скрины заказа: прочитаем их и сверим с магазином." />
    );
  }
  return (
    <div className="flex flex-col gap-6">
      {found.map((s) => (
        <section key={s.key} aria-label={s.title}>
          <h2 className="mb-2 flex items-baseline gap-2 text-[16px] font-semibold">
            {s.title}
            {s.key === "waiting" && <span className="tabular text-[13px] font-medium text-[var(--text-muted)]">{s.items.length}</span>}
          </h2>
          <div className="panel overflow-hidden">
            <div aria-hidden className={cn("hidden gap-x-4 border-b border-[var(--line)] py-2 pl-4 pr-16 text-[12px] text-[var(--text-muted)] md:grid", COLUMNS)}>
              <span>Заказ поставщику</span>
              <span>Товары</span>
              <span>Состояние</span>
              <span>Создана</span>
            </div>
            <ul>
              {s.items.map((c) => (
                <SupplyRow key={c.id} card={c} />
              ))}
            </ul>
          </div>
        </section>
      ))}
    </div>
  );
}
