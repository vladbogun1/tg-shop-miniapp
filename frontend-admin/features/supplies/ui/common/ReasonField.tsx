"use client";

import { Textarea } from "@/components/ui/Textarea";
import { cn } from "@/lib/cn";

const REASON_MAX = 500;

/** Причина: частые — одним нажатием, остальные словами. */
export function ReasonField({ reasons, value, onChange, max = REASON_MAX }: { reasons: readonly string[]; value: string; onChange(value: string): void; max?: number }) {
  return (
    <div className="flex flex-col gap-2">
      <div role="group" aria-label="Частые причины" className="flex flex-wrap gap-2">
        {reasons.map((r) => (
          <button
            key={r}
            type="button"
            aria-pressed={value === r}
            onClick={() => onChange(r)}
            className={cn("focusable min-h-11 rounded-[var(--r-md)] border bg-[var(--surface-2)] px-3 py-2 text-left text-[14px] leading-snug hover:bg-[var(--surface-hover)]", value === r ? "border-[var(--accent)]" : "border-[var(--line-strong)]")}
          >
            {r}
          </button>
        ))}
      </div>
      <Textarea label="Причина" rows={2} maxLength={max} className="text-[16px]" value={value} onChange={(e) => onChange(e.target.value)} />
    </div>
  );
}
