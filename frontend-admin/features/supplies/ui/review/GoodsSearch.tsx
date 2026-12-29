"use client";

import { Search } from "lucide-react";
import { useState, type ReactNode } from "react";
import { Input } from "@/components/ui/Input";
import { Skeleton } from "@/components/ui/Skeleton";
import { cn } from "@/lib/cn";
import { useDebounced } from "@/lib/use-debounced";
import { Button } from "@shop/ui/admin-button";
import type { SupplyShopCard } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useCandidates } from "../../queries/supplies";
import { Candidate } from "./CandidateList";

const TITLE_MAX = 255;

/** Найти товар по всему магазину; сравнивать его не с чем. `after` — что предложить под найденным, `except` — что показывать незачем. */
export function GoodsSearch({ start, except, onPick, after }: { start: string; except?: string; onPick(card: SupplyShopCard): void; after?(typed: string): ReactNode }) {
  const { view } = useDesk();
  const [text, setText] = useState(start);
  const typed = text.trim();
  const q = useDebounced(typed, 300);
  const found = useCandidates(view.id, null, q);
  const list = q === "" ? undefined : found.data?.filter((c) => c.card.value !== except);
  return (
    <div className="flex flex-col gap-3">
      <Input data-autofocus value={text} maxLength={TITLE_MAX} onChange={(e) => setText(e.target.value)} placeholder="Что написано на вещи" aria-label="Поиск товара в магазине" type="search" enterKeyHint="search" className="text-[16px]" icon={<Search className="h-4 w-4" />} />
      {found.isError ? (
        <div className="flex flex-wrap items-center justify-between gap-2 text-[13px] text-[var(--text-muted)]">
          Не удалось найти товары
          <Button size="sm" onClick={() => void found.refetch()}>
            Повторить
          </Button>
        </div>
      ) : q !== "" && !list ? (
        <Skeleton className="h-[76px] w-full" />
      ) : (
        list && (
          <ul className={cn("flex flex-col gap-2", found.isPlaceholderData && "opacity-60")}>
            {list.map((c) => (
              <Candidate key={c.card.value} plain candidate={c} chosen={false} busy={false} onPick={() => onPick(c.card)} />
            ))}
            {list.length === 0 && <li className="py-3 text-center text-[13px] text-[var(--text-muted)]">Ничего не нашли</li>}
          </ul>
        )
      )}
      {after?.(typed)}
    </div>
  );
}
