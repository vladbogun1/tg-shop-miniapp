"use client";

/** «Ответить»: кнопка рядом с сообщением и полоска над полем ввода с сообщением, на которое отвечают. */
import { Reply, X } from "lucide-react";

export function ReplyButton({ label, onClick }: { label: string; onClick: () => void }) {
  return (
    <button
      type="button"
      data-analytics="chat-reply"
      aria-label={label}
      title={label}
      onClick={onClick}
      className="grid h-9 w-9 shrink-0 place-items-center self-end rounded-full text-[var(--muted)] opacity-70 transition-[color,opacity] hover:text-[var(--accent-hi)] hover:opacity-100 focus-visible:opacity-100"
    >
      <Reply className="h-4 w-4" strokeWidth={2.25} aria-hidden />
    </button>
  );
}

export function ReplyStrip({ title, text, cancelLabel, onCancel }: { title: string; text: string; cancelLabel: string; onCancel: () => void }) {
  return (
    <div className="mb-2 flex items-center gap-2 rounded-[var(--r,6px)] border-l-2 border-[var(--accent)] bg-[var(--surface-2)] px-2.5 py-1.5">
      <span className="min-w-0 flex-1">
        <span className="block truncate text-[12px] font-semibold text-[var(--accent-hi)]">{title}</span>
        <span className="line-clamp-1 text-[12px] text-[var(--muted)] [overflow-wrap:anywhere]">{text}</span>
      </span>
      <button
        type="button"
        data-analytics="chat-reply-cancel"
        aria-label={cancelLabel}
        onClick={onCancel}
        className="grid h-9 w-9 shrink-0 place-items-center rounded-full text-[var(--muted)] hover:text-[var(--ink)]"
      >
        <X className="h-4 w-4" strokeWidth={2.5} aria-hidden />
      </button>
    </div>
  );
}
