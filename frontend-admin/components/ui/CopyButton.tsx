"use client";

import { Check, Copy } from "lucide-react";
import { useState } from "react";
import { cn } from "@/lib/cn";
import { copyText } from "@shop/ui/copy-text";
import { toast } from "@shop/ui/toast";

/** Small square "copy" button; shows a check for a moment after copying. */
export function CopyButton({
  value,
  label = "Скопировать",
  className,
}: {
  value: string | null | undefined;
  /** Accessible name / tooltip, e.g. "Скопировать телефон". */
  label?: string;
  className?: string;
}) {
  const [done, setDone] = useState(false);
  if (!value) return null;
  return (
    <button
      type="button"
      title={label}
      aria-label={label}
      onClick={async (e) => {
        e.stopPropagation();
        if (await copyText(value)) {
          setDone(true);
          setTimeout(() => setDone(false), 1200);
        } else {
          toast.error("Не удалось скопировать");
        }
      }}
      className={cn(
        "nb-press hit grid h-7 w-7 shrink-0 place-items-center rounded-[var(--r-sm)] border border-[var(--line)] bg-[var(--surface-2)] text-[var(--text-muted)] transition-colors hover:border-[var(--line-strong)] hover:text-[var(--text)]",
        className
      )}
    >
      {done ? <Check className="h-3.5 w-3.5 text-[var(--ok)]" /> : <Copy className="h-3.5 w-3.5" />}
    </button>
  );
}
