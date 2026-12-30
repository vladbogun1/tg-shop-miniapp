"use client";

import { ChevronRight, Sparkles, X } from "lucide-react";
import { useState } from "react";
import { RECAP_YEAR } from "../queries";
import { markRecapSeen } from "../seen";
import { RecapOverlay } from "./RecapOverlay";

/** Плашка «Итоги года готовы»: до первого просмотра или «×» на этом устройстве. */
export function RecapBanner() {
  const [open, setOpen] = useState(false);
  // «Просмотрено» ставим при закрытии: иначе плашка исчезла бы вместе с открытыми из неё итогами.
  if (open) return <RecapOverlay onClose={markRecapSeen} />;
  return (
    <div className="card mb-4 flex items-center gap-1 pr-1.5" data-app-chrome data-testid="year-recap-banner">
      <button type="button" onClick={() => setOpen(true)} className="group flex min-w-0 flex-1 items-center gap-3 rounded-[var(--r-lg)] p-2.5 text-left">
        <span className="accent-tint grid h-9 w-9 shrink-0 place-items-center rounded-[var(--r-md)]">
          <Sparkles className="h-[18px] w-[18px]" aria-hidden />
        </span>
        <span className="min-w-0 flex-1">
          <span className="block text-[13px] font-semibold leading-snug text-[var(--ink)]">Итоги {RECAP_YEAR} года готовы</span>
          <span className="block text-[13px] leading-snug text-[var(--text-muted)]">Общая история магазина и твоя личная</span>
        </span>
        <ChevronRight className="h-4 w-4 shrink-0 text-[var(--text-faint)] group-hover:text-[var(--text)]" aria-hidden />
      </button>
      <button
        type="button"
        onClick={markRecapSeen}
        aria-label="Скрыть «Итоги года»"
        className="hit grid h-9 w-9 shrink-0 place-items-center rounded-[var(--r-sm)] text-[var(--text-muted)] hover:bg-[var(--surface-2)] hover:text-[var(--text)]"
      >
        <X className="h-5 w-5" />
      </button>
    </div>
  );
}
