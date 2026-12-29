"use client";

import { Check } from "lucide-react";
import { cn } from "@/lib/cn";

export interface ChoiceOption<T extends string> {
  value: T;
  title: string;
  note: string;
}

/** Вопрос с двумя-тремя ответами. Ничего не выбрано заранее: ответ должен дать человек. */
export function Choice<T extends string>({ question, options, value, onChange }: { question: string; options: readonly ChoiceOption<T>[]; value: T | null; onChange(value: T): void }) {
  return (
    <div role="group" aria-label={question} className="flex flex-col gap-2">
      <b className="text-[15px] leading-snug">{question}</b>
      {options.map((o) => {
        const on = value === o.value;
        return (
          <button
            key={o.value}
            type="button"
            aria-pressed={on}
            onClick={() => onChange(o.value)}
            className={cn("focusable flex min-h-[60px] items-center justify-between gap-3 rounded-[var(--r-lg)] border bg-[var(--surface-2)] px-4 py-2.5 text-left hover:bg-[var(--surface-hover)]", on ? "border-[var(--accent)]" : "border-[var(--line-strong)]")}
          >
            <span className="min-w-0">
              <b className="block text-[15px] font-semibold leading-snug">{o.title}</b>
              <span className="text-[13px] leading-snug text-[var(--text-muted)]">{o.note}</span>
            </span>
            <Check className={cn("h-5 w-5 shrink-0 text-[var(--accent-hi)]", !on && "invisible")} aria-hidden />
          </button>
        );
      })}
    </div>
  );
}
