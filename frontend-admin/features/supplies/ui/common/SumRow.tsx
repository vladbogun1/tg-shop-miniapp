import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

/** Строка счёта внутри `<dl>`: что это и сколько. */
export function SumRow({ label, children, strong }: { label: ReactNode; children: ReactNode; strong?: boolean }) {
  return (
    <div className={cn("flex min-h-10 items-center justify-between gap-4 py-1 text-[14px]", strong && "border-t border-[var(--line)] font-bold")}>
      <dt className={cn("min-w-0", !strong && "text-[var(--text-muted)]")}>{label}</dt>
      <dd className="tabular shrink-0 text-right">{children}</dd>
    </div>
  );
}
