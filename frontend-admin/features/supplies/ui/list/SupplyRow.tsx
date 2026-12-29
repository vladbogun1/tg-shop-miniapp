"use client";

import { ChevronRight, Package, Trash2, Undo2 } from "lucide-react";
import Link from "next/link";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { Badge } from "@/components/ui/Badge";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { formatDayMonth } from "@shop/core/time";
import { positions, units } from "../../model/format";
import { stateOf } from "../../model/list";
import type { SupplyCard } from "../../model/types";
import { useBin } from "./use-bin";

/** Колонки списка на ПК; на телефоне та же строка становится карточкой. */
export const COLUMNS = "md:grid-cols-[minmax(185px,1.3fr)_minmax(145px,1fr)_minmax(160px,1fr)_minmax(90px,.6fr)_18px]";

export function SupplyRow({ card }: { card: SupplyCard }) {
  const state = stateOf(card);
  const off = card.deleted || card.phase === "CANCELLED" || card.phase === "MERGED";
  return (
    <li className={cn("relative flex items-center border-t border-[var(--line)] first:border-t-0 hover:bg-[var(--surface-hover)]", off && "opacity-70")}>
      <Link href={`/supplies/${card.id}`} className={cn("focusable grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-2.5 py-3.5 pl-4 pr-2", COLUMNS)}>
        <div className="min-w-0 max-md:pr-11">
          <h3 className="truncate text-[15px] font-semibold">
            №{card.id} · {card.supplier || card.title}
          </h3>
          <p className="tabular text-[13px] text-[var(--text-muted)]">
            {card.sums.units > 0 ? `${positions(card.sums.lines)} · ${units(card.sums.units)}` : "Товаров пока нет"}
            {card.sums.costUahMinor !== null && card.sums.costUahMinor > 0 && ` · ${money(card.sums.costUahMinor)}`}
          </p>
        </div>
        <Pictures card={card} />
        <div className="min-w-0 max-md:row-start-2">
          <Badge tone={state.tone}>{state.text}</Badge>
          {state.note && <p className="mt-1 text-[13px] text-[var(--text-muted)]">{state.note}</p>}
        </div>
        <div className="min-w-0 text-[13px] max-md:hidden">
          {formatDayMonth(card.createdAt)}
          {card.owner && <p className="truncate text-[var(--text-muted)]">{card.owner}</p>}
        </div>
        <ChevronRight className="h-[18px] w-[18px] text-[var(--text-faint)] max-md:hidden" aria-hidden />
      </Link>
      <RowMenu card={card} />
    </li>
  );
}

function Pictures({ card }: { card: SupplyCard }) {
  const more = card.products - card.pictures.length;
  if (card.products === 0) return <span className="max-md:hidden" />;
  return (
    <div className="flex items-center gap-1.5 max-md:col-start-2 max-md:row-start-2 max-md:self-end">
      {card.pictures.length === 0 && <Package className="h-5 w-5 text-[var(--text-faint)]" aria-hidden />}
      {card.pictures.map((key) => (
        <Image key={key} imageKey={key} alt="" size={120} className="h-10 w-10 rounded-[var(--r-md)] bg-white" />
      ))}
      {more > 0 && <span className="tabular text-[13px] text-[var(--text-muted)]">+{more}</span>}
    </div>
  );
}

/** Удалить можно только неподтверждённый заказ; дальше это уже отмена, она внутри поставки. */
function RowMenu({ card }: { card: SupplyCard }) {
  const bin = useBin();
  const draft = card.phase === "READING" || card.phase === "REVIEW";
  const items: MenuItem[] = card.deleted
    ? [{ key: "restore", label: "Восстановить", icon: <Undo2 className="h-4 w-4" />, onSelect: () => bin.restore(card.id) }]
    : [{ key: "delete", label: "Удалить", icon: <Trash2 className="h-4 w-4" />, danger: true, onSelect: () => void bin.remove(card.id) }];
  // Пустое место держит колонки ровными.
  if (!draft) return <span className="w-14 shrink-0 max-md:hidden" />;
  return (
    <div className="shrink-0 pr-3 max-md:absolute max-md:right-0 max-md:top-2.5">
      <ActionMenu title={`Поставка №${card.id}`} items={items} label={`Действия с поставкой №${card.id}`} busy={bin.busy} />
    </div>
  );
}
