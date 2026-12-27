"use client";

import { ChevronRight, Newspaper, X } from "lucide-react";
import Link from "next/link";
import { bannerText } from "../model/note";
import { useMarkReleasesSeen } from "../queries";

/** Плашка «Что нового»: одна строка-ссылка на страницу, «×» — больше не показывать это обновление. */
export function ReleaseBanner({ count, title, lastId }: { count: number; title: string; lastId: number }) {
  const seen = useMarkReleasesSeen();
  return (
    <div className="card mb-4 flex items-center gap-1 pr-1.5" data-app-chrome data-testid="release-banner">
      <Link href="/whats-new" className="group flex min-w-0 flex-1 items-center gap-3 rounded-[var(--r-lg)] p-2.5">
        <span className="accent-tint grid h-9 w-9 shrink-0 place-items-center rounded-[var(--r-md)]">
          <Newspaper className="h-[18px] w-[18px]" aria-hidden />
        </span>
        <span className="min-w-0 flex-1">
          <span className="block text-[13px] font-semibold leading-snug text-[var(--ink)]">Что нового</span>
          <span className="line-clamp-2 text-[13px] leading-snug text-[var(--text-muted)] sm:line-clamp-1">{bannerText(count, title)}</span>
        </span>
        <ChevronRight className="h-4 w-4 shrink-0 text-[var(--text-faint)] group-hover:text-[var(--text)]" aria-hidden />
      </Link>
      <button
        type="button"
        onClick={() => seen.mutate(lastId)}
        aria-label="Скрыть «Что нового»"
        className="hit grid h-9 w-9 shrink-0 place-items-center rounded-[var(--r-sm)] text-[var(--text-muted)] hover:bg-[var(--surface-2)] hover:text-[var(--text)]"
      >
        <X className="h-5 w-5" />
      </button>
    </div>
  );
}
