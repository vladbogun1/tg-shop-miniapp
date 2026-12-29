import { ChevronRight } from "lucide-react";

/** Один из вариантов решения: нажатие сразу ведёт дальше. */
export function Option({ title, note, onClick }: { title: string; note: string; onClick(): void }) {
  return (
    <button type="button" onClick={onClick} className="focusable flex min-h-[60px] items-center justify-between gap-3 rounded-[var(--r-lg)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-4 py-2.5 text-left hover:bg-[var(--surface-hover)]">
      <span className="min-w-0">
        <b className="block break-words text-[15px] font-semibold leading-snug">{title}</b>
        <span className="text-[13px] leading-snug text-[var(--text-muted)]">{note}</span>
      </span>
      <ChevronRight className="h-4 w-4 shrink-0 text-[var(--text-muted)]" aria-hidden />
    </button>
  );
}
