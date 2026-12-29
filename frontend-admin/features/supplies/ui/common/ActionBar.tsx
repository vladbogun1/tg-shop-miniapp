"use client";

import { Button } from "@shop/ui/admin-button";
import type { ReactNode } from "react";

/** Нижняя полоса экрана: одно следующее действие и что после него будет. */
export function ActionBar({ action, note, onAction, loading, disabled }: { action: string; note: ReactNode; onAction: () => void; loading?: boolean; disabled?: boolean }) {
  return (
    <div className="sticky bottom-[var(--bottom-nav)] z-30 -mx-4 mt-6 border-t border-[var(--line-strong)] bg-[rgba(19,19,21,.96)] px-4 py-3 backdrop-blur-md lg:-mx-7 lg:-mb-7 lg:px-7">
      <div className="flex flex-col gap-2 sm:min-h-12 sm:flex-row sm:items-center sm:justify-between sm:gap-4">
        <div className="min-w-0 text-[13px] leading-snug text-[var(--text-muted)]" aria-live="polite">
          {note}
        </div>
        <Button variant="accent" size="lg" loading={loading} disabled={disabled} onClick={onAction} className="min-h-[52px] w-full shrink-0 sm:w-auto sm:min-w-[245px]">
          {action}
        </Button>
      </div>
    </div>
  );
}
