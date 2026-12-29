"use client";

import { PackageOpen, Search } from "lucide-react";
import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { Skeleton } from "@/components/ui/Skeleton";
import { cn } from "@/lib/cn";
import { useDebounced } from "@/lib/use-debounced";
import { newIdempotencyKey } from "@shop/core/http";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { UNKNOWN, type FoundGoods } from "../../model/count";
import { useDesk } from "../../queries/desk";
import { useCandidates } from "../../queries/supplies";
import { Candidate } from "../review/CandidateList";

const TITLE_MAX = 255;

/** В коробке лежит то, чего нет в списке: найти это в магазине или записать своими словами. */
export function AddGoodsSheet({ start, onAdd, onClose }: { start: string; onAdd(goods: FoundGoods): void; onClose(): void }) {
  const { view } = useDesk();
  const [text, setText] = useState(start);
  const typed = text.trim();
  const q = useDebounced(typed, 300);
  const found = useCandidates(view.id, null, q);
  const list = q === "" ? undefined : found.data;
  return (
    <Modal open onClose={onClose} title="Товара нет в списке" size="dialog" backClose="supply-add-goods">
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
                <Candidate key={c.card.value} plain candidate={c} chosen={false} busy={false} onPick={(goods) => onAdd({ goods, title: c.card.title, variant: c.card.variant, picture: c.card.picture })} />
              ))}
              {list.length === 0 && <li className="py-3 text-center text-[13px] text-[var(--text-muted)]">В магазине такого нет</li>}
            </ul>
          )
        )}
        {typed !== "" && (
          <div className="flex flex-col gap-1.5">
            <Button variant="outline" size="lg" icon={<PackageOpen className="h-4 w-4" />} onClick={() => onAdd({ goods: UNKNOWN + newIdempotencyKey(), title: typed, variant: null, picture: null })}>
              В магазине такого нет
            </Button>
            <span className="text-[12px] text-[var(--text-muted)]">Запишем как «{typed}» и отложим отдельно, на склад не зачислим</span>
          </div>
        )}
      </div>
    </Modal>
  );
}
