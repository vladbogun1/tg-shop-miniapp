"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";

/** Шапка соседнего вида раздела: из него возвращаются к списку поставок. Верхняя строка телефона называет раздел, а не вид, поэтому заголовок виден и там. */
export function ViewHead({ title, subtitle, actions }: { title: string; subtitle: string; actions?: ReactNode }) {
  return (
    <header className="mb-4 flex flex-col gap-2 lg:mb-5">
      <Link href="/supplies" className="focusable inline-flex min-h-9 items-center gap-1.5 self-start rounded-[var(--r-sm)] text-[13px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
        <ArrowLeft className="h-4 w-4" aria-hidden />
        Поставки
      </Link>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div className="min-w-0">
          <h1 className="page-title text-[22px] leading-tight sm:text-[26px]">{title}</h1>
          <p className="mt-1 text-[13px] leading-snug text-[var(--text-muted)] lg:text-[14px]">{subtitle}</p>
        </div>
        {actions && <div className="flex min-w-0 max-w-full flex-wrap items-center gap-2">{actions}</div>}
      </div>
    </header>
  );
}
