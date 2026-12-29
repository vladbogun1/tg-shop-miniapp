"use client";

import { Pencil } from "lucide-react";
import { useState } from "react";
import { cn } from "@/lib/cn";
import { formatDate } from "@shop/core/time";
import { editOf } from "../../model/edit-queue";
import { typedNumber } from "../../model/format";
import type { SupplyField } from "../../model/types";
import { cleanValue, VALUE_HINT, type ValueKind } from "../../model/value";
import { useDesk } from "../../queries/desk";

interface Props {
  field: SupplyField;
  /** Строка, документ, карточка или валюта; пусто — сама поставка. */
  target: string;
  /** Что стоит в этом поле на сервере. */
  server: string | undefined;
  kind: ValueKind;
  label: string;
  /** Знак валюты перед числом. */
  sign?: string;
  /** Что показать вместо пустого значения. */
  empty?: string;
  readOnly?: boolean;
  className?: string;
}

const MODE = { money: "decimal", rate: "decimal", count: "numeric", text: "text", date: undefined } as const;

/** Слова и даты — как есть, числам нужен вид. */
function seen(kind: ValueKind, value: string): string {
  if (kind === "text") return value;
  return kind === "date" ? formatDate(value) : typedNumber(value);
}

/** Значение, которое правят на том же месте, где читают: нажал, поправил, ушёл — сохранено. */
export function EditableValue(props: Props) {
  const { field, target, server, kind, label, sign = "", empty = "—", readOnly, className } = props;
  const desk = useDesk();
  const [typing, setTyping] = useState(false);
  const value = desk.value(field, target, server);
  const edit = editOf(desk.lane.queue, field, target);
  const shown = value === "" ? empty : `${sign}${sign && " "}${seen(kind, value)}`;

  if (readOnly || !desk.editable) return <span className={className}>{shown}</span>;
  if (typing) return <Typing {...props} value={value} onDone={() => setTyping(false)} />;
  return (
    <button
      type="button"
      onClick={() => setTyping(true)}
      aria-label={`${label}: ${shown}. Изменить`}
      className={cn(
        "focusable inline-flex min-h-8 min-w-0 items-center gap-1 rounded-[var(--r-sm)] text-left underline decoration-[#999] decoration-dotted underline-offset-[5px] pointer-coarse:min-h-11",
        edit && "opacity-70",
        (edit?.state === "conflict" || edit?.state === "failed") && "text-[var(--danger-ink)] opacity-100",
        className,
      )}
    >
      <span className="min-w-0 break-words">{shown}</span>
      <Pencil className="h-3 w-3 shrink-0 opacity-55" aria-hidden />
    </button>
  );
}

function Typing({ field, target, server, kind, label, value, onDone }: Props & { value: string; onDone: () => void }) {
  const desk = useDesk();
  const [text, setText] = useState(kind === "text" || kind === "date" ? value : typedNumber(value));
  const clean = cleanValue(kind, text);

  const save = () => {
    // Непонятное не сохраняем и не подменяем: остаётся то, что было.
    if (clean !== null && clean !== value) desk.edit(field, target, clean, server);
    onDone();
  };
  return (
    <input
      autoFocus
      type={kind === "date" ? "date" : "text"}
      value={text}
      inputMode={MODE[kind]}
      aria-label={label}
      aria-invalid={clean === null}
      title={clean === null ? VALUE_HINT[kind] : undefined}
      onFocus={(e) => kind !== "date" && e.target.select()}
      onChange={(e) => setText(e.target.value)}
      onBlur={save}
      onKeyDown={(e) => {
        if (e.key === "Enter") e.currentTarget.blur();
        if (e.key === "Escape") {
          e.stopPropagation();
          onDone();
        }
      }}
      className={cn(
        "h-11 min-w-0 rounded-[var(--r-sm)] border border-[#B5B5B8] bg-white px-2 text-[16px] text-[#18181A] outline-none focus:border-[var(--accent)]",
        kind === "text" ? "w-full" : kind === "date" ? "w-full max-w-[160px]" : "w-full max-w-[125px]",
        clean === null && "!border-[var(--danger)]",
      )}
    />
  );
}
