"use client";

import { Check } from "lucide-react";
import { useState } from "react";
import { cn } from "@/lib/cn";
import { Button } from "@shop/ui/admin-button";
import type { SupplyAsk } from "../../model/types";
import { cleanValue, VALUE_HINT, type ValueKind } from "../../model/value";

const KIND: Partial<Record<SupplyAsk["answer"], ValueKind>> = { MONEY: "money", COUNT: "count", TEXT: "text" };
const MODE = { money: "decimal", rate: "decimal", count: "numeric", text: "text", date: "text" } as const;

interface Props {
  ask: SupplyAsk;
  /** Ответ, который сейчас отправляется. */
  sending: string | null;
  onAnswer(value: string): void;
}

/** Ответы на вопрос. Все одинаковые на вид: ни один не подсказан. Одно нажатие отвечает. */
export function AnswerForm({ ask, sending, onAnswer }: Props) {
  const kind = KIND[ask.answer];
  return (
    <div className="flex flex-col gap-3">
      {kind && <Typed kind={kind} label={ask.prompt ?? "Ответ"} busy={sending !== null} onAnswer={onAnswer} />}
      <div className="grid gap-2 sm:grid-cols-2">
        {ask.choices.map((c) => (
          <button
            key={c.value}
            type="button"
            disabled={sending !== null}
            onClick={() => onAnswer(c.value)}
            className={cn(
              "focusable flex min-h-[58px] items-center justify-between gap-2 rounded-[var(--r-lg)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-4 py-2 text-left text-[15px] font-medium leading-snug hover:bg-[var(--surface-3)]",
              sending !== null && (sending === c.value ? "border-[var(--ok)]" : "opacity-50"),
            )}
          >
            {c.label}
            {sending === c.value && <Check className="h-4 w-4 shrink-0 text-[var(--ok)]" aria-hidden />}
          </button>
        ))}
      </div>
    </div>
  );
}

function Typed({ kind, label, busy, onAnswer }: { kind: ValueKind; label: string; busy: boolean; onAnswer(value: string): void }) {
  const [text, setText] = useState("");
  const clean = cleanValue(kind, text);
  const wrong = text !== "" && clean === null;
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (clean) onAnswer(clean);
      }}
      className="flex flex-col gap-1.5"
    >
      <div className="flex gap-2">
        <input
          autoFocus
          value={text}
          onChange={(e) => setText(e.target.value)}
          inputMode={MODE[kind]}
          aria-label={label}
          aria-invalid={wrong}
          autoComplete="off"
          className={cn(
            "h-[52px] min-w-0 flex-1 rounded-[var(--r-md)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-4 text-[18px] font-semibold outline-none focus:border-[var(--accent)]",
            wrong && "!border-[var(--danger)]",
          )}
        />
        <Button type="submit" variant="accent" size="lg" className="h-[52px]" disabled={!clean || busy} loading={busy}>
          Готово
        </Button>
      </div>
      {wrong && <span className="text-[12px] text-[var(--danger-ink)]">{VALUE_HINT[kind]}</span>}
    </form>
  );
}
