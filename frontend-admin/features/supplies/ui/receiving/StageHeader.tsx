"use client";

import { ArrowLeft } from "lucide-react";
import type { ReactNode } from "react";
import { formatDayMonth } from "@shop/core/time";
import { useDesk } from "../../queries/desk";
import type { SupplyBoxHead } from "../../model/types";
import { SaveIndicator } from "../common/SaveIndicator";
import { StuckEdits } from "../common/StuckEdits";

/** Шапка шага приёмки. Без количества из заказа: пока коробку считают, его нигде не видно. */
export function StageHeader({ title, back, onBack, box, actions }: { title: string; back: string; onBack: () => void; box: SupplyBoxHead; actions?: ReactNode }) {
  const { view } = useDesk();
  return (
    <>
      <header className="mb-4 flex flex-col gap-2">
        <button type="button" onClick={onBack} className="focusable inline-flex min-h-9 items-center gap-1.5 self-start rounded-[var(--r-sm)] text-[13px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
          <ArrowLeft className="h-4 w-4" aria-hidden />
          {back}
        </button>
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0 flex-1">
            <h1 className="page-title text-[22px] leading-tight sm:text-[26px]">{title}</h1>
            <div className="mt-1.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-[13px] text-[var(--text-muted)]">
              <span>
                Поставка №{view.id} · Коробка №{box.no} · {formatDayMonth(box.receivedAt)}
              </span>
              <SaveIndicator />
            </div>
          </div>
          {actions}
        </div>
      </header>
      <StuckEdits />
    </>
  );
}
