"use client";

import { ChevronRight } from "lucide-react";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { shelfState } from "../../model/shelf";
import type { SupplyShelfCard } from "../../model/types";

/** Товары поставки, которых покупатели ещё не видят. */
export function ShelfList({ cards, onOpen }: { cards: readonly SupplyShelfCard[]; onOpen(productId: string): void }) {
  const hidden = cards.filter((c) => !c.active && !c.archived);
  if (hidden.length === 0) return null;
  return (
    <section className="panel mt-2.5 p-4">
      <h2 className="text-[15px] font-semibold">Покупатели пока не видят · {hidden.length}</h2>
      <ul className="mt-2 flex flex-col gap-2">
        {hidden.map((c) => {
          const state = shelfState(c);
          return (
            <li key={c.productId}>
              <button type="button" onClick={() => onOpen(c.productId)} className="focusable flex min-h-14 w-full items-center gap-3 rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] p-2 text-left hover:bg-[var(--surface-hover)]">
                <Image imageKey={c.picture} alt="" size={200} className="h-12 w-12 shrink-0 rounded-[var(--r-sm)]" />
                <span className="min-w-0 flex-1 text-[13px] leading-snug">
                  <b className="block break-words text-[14px] font-semibold">{c.title}</b>
                  <span className={cn(state.ready ? "text-[var(--text-muted)]" : "text-[#F6B84B]")}>{state.text}</span>
                </span>
                {c.priceMinor > 0 && <span className="tabular shrink-0 text-[14px] font-semibold">{money(c.priceMinor)}</span>}
                <ChevronRight className="h-4 w-4 shrink-0 text-[var(--text-muted)]" aria-hidden />
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
