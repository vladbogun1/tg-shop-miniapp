"use client";

import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { Skeleton } from "@/components/ui/Skeleton";
import { useDebounced } from "@/lib/use-debounced";
import { Button } from "@shop/ui/admin-button";
import type { SupplyCard } from "../../model/types";
import { useSupplyList } from "../../queries/supplies";
import { Option } from "./Option";

interface Props {
  question: string;
  /** Какие поставки можно выбрать. */
  fits(supply: SupplyCard): boolean;
  /** Что сказать о поставке, кроме номера, названия и поставщика. */
  note(supply: SupplyCard): string;
  empty: string;
  onPick(id: string): void;
}

/** Выбор другой поставки: поиск и список подходящих. */
export function SupplyPick({ question, fits, note, empty, onPick }: Props) {
  const [text, setText] = useState("");
  const q = useDebounced(text.trim(), 300);
  const list = useSupplyList({ q, group: "ALL", supplier: null });
  const found = (list.data?.pages ?? []).flatMap((p) => p.items).filter(fits);
  return (
    <div className="flex flex-col gap-3">
      <b className="text-[15px]">{question}</b>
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
            <Option key={s.id} title={`№${s.id} · ${s.title}`} note={[s.supplier, note(s)].filter(Boolean).join(" · ")} onClick={() => onPick(s.id)} />
          ))}
          {found.length === 0 && !list.hasNextPage && <p className="py-3 text-center text-[13px] text-[var(--text-muted)]">{empty}</p>}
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
