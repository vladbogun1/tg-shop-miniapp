"use client";

import { PackagePlus, Search } from "lucide-react";
import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { Skeleton } from "@/components/ui/Skeleton";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { useDebounced } from "@/lib/use-debounced";
import { money } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { missingText } from "../../model/ledger";
import type { SupplyCandidate } from "../../model/types";
import { useCandidates } from "../../queries/supplies";

/** Что значит «такого товара в магазине нет»: под эту строку заведут новую карточку. */
const NEW = "NEW";

interface Props {
  supplyId: string;
  lineId: string;
  /** Выбранный сейчас товар. */
  chosen: string | null;
  busy: boolean;
  onPick(value: string): void;
}

/** Карточки магазина, похожие на строку заказа. Каждое отличие написано словом — сравнивать самому не нужно. */
export function CandidateList({ supplyId, lineId, chosen, busy, onPick }: Props) {
  const [text, setText] = useState("");
  const q = useDebounced(text.trim(), 300);
  const found = useCandidates(supplyId, lineId, q);
  return (
    <div className="flex flex-col gap-3">
      <Input value={text} onChange={(e) => setText(e.target.value)} placeholder="Название, цвет или модель" aria-label="Поиск товара" type="search" enterKeyHint="search" className="text-[16px]" icon={<Search className="h-4 w-4" />} />
      {found.isError ? (
        <div className="flex flex-wrap items-center justify-between gap-2 text-[13px] text-[var(--text-muted)]">
          Не удалось найти товары
          <Button size="sm" onClick={() => void found.refetch()}>
            Повторить
          </Button>
        </div>
      ) : !found.data ? (
        <div className="flex flex-col gap-2">
          <Skeleton className="h-[76px] w-full" />
          <Skeleton className="h-[76px] w-full" />
        </div>
      ) : (
        <ul className={cn("flex flex-col gap-2", found.isPlaceholderData && "opacity-60")}>
          {found.data.map((c) => (
            <Candidate key={c.card.value} candidate={c} chosen={c.card.value === chosen} busy={busy} onPick={onPick} />
          ))}
          {found.data.length === 0 && <li className="py-4 text-center text-[13px] text-[var(--text-muted)]">Совпадений нет. Попробуйте другое название.</li>}
        </ul>
      )}
      <Button variant="outline" size="lg" disabled={busy} icon={<PackagePlus className="h-4 w-4" />} onClick={() => onPick(NEW)}>
        Товара нет в магазине
      </Button>
    </div>
  );
}

/** `plain` — товар просто ищут, сравнивать его не с чем. */
export function Candidate({ candidate, chosen, busy, onPick, plain }: { candidate: SupplyCandidate; chosen: boolean; busy: boolean; onPick(value: string): void; plain?: boolean }) {
  const { card, differences, doubts, before } = candidate;
  return (
    <li className={cn("rounded-[var(--r-lg)] border border-[var(--line)] bg-[var(--surface-2)]", chosen && "border-[var(--ok)]")}>
      <button type="button" disabled={busy} onClick={() => onPick(card.value)} className="focusable flex w-full items-center gap-3 rounded-[var(--r-lg)] p-2.5 text-left hover:bg-[var(--surface-hover)] disabled:opacity-60">
        <Image imageKey={card.picture} alt="" size={200} className="h-16 w-16 shrink-0 rounded-[var(--r-md)]" />
        <span className="min-w-0 flex-1">
          <b className="block break-words text-[14px] font-semibold leading-snug">{card.title}</b>
          {card.variant && <span className="block text-[13px] text-[var(--text-muted)]">{card.variant}</span>}
          {before && <span className="mt-1 block text-[12px] font-semibold leading-snug text-[#54D98A]">В прошлый раз выбирали этот товар</span>}
          {!plain && <Words differences={differences} doubts={doubts} open={missingText(card)} />}
        </span>
        <span className="shrink-0 text-right text-[12px] text-[var(--text-muted)]">
          <b className="tabular block font-display text-[15px] text-[var(--text)]">{money(card.priceMinor)}</b>
          {card.stock} на складе
        </span>
      </button>
      {!plain && card.variantId !== null && (
        <button
          type="button"
          disabled={busy}
          onClick={() => onPick(`${card.productId}/${NEW}`)}
          className="focusable min-h-9 w-full rounded-b-[var(--r-lg)] border-t border-[var(--line)] px-3 text-left text-[12px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11"
        >
          Это новый вариант этого товара
        </button>
      )}
    </li>
  );
}

/** `open` — что указано только с одной стороны или разными словами: такое не названо совпавшим. */
function Words({ differences, doubts, open }: { differences: readonly string[]; doubts: readonly string[]; open: string }) {
  const unsure = [...doubts.filter((d) => d !== "?"), ...(open ? [open] : [])];
  if (differences.length > 0) return <span className="mt-1 block text-[12px] leading-snug text-[#FFCA70]">Отличается: {differences.join(", ")}</span>;
  if (unsure.length > 0) return <span className="mt-1 block text-[12px] leading-snug text-[var(--text-muted)]">Проверьте: {unsure.join(", ")}</span>;
  if (doubts.length > 0) return <span className="mt-1 block text-[12px] leading-snug text-[var(--text-muted)]">В карточке мало сведений для сравнения</span>;
  return <span className="mt-1 block text-[12px] leading-snug text-[#54D98A]">Всё совпадает</span>;
}
