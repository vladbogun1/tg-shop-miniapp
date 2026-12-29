"use client";

import { Undo2, X } from "lucide-react";
import { useState } from "react";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { QtyStepper } from "@shop/ui/primitives";
import { COUNT_MAX, type Counted, type CountLine } from "../../model/count";
import { units } from "../../model/format";

const QUICK = [0, 1, 2, 3];

/** Сколько штук перед человеком. Ничего не выбрано заранее, а сколько ждали — не подсказываем. */
export function UnitButtons({ value, label, onChange }: { value: number | null; label: string; onChange: (n: number) => void }) {
  const [typing, setTyping] = useState(false);
  const other = value !== null && value > QUICK[QUICK.length - 1];
  const enter = (text: string) => {
    setTyping(false);
    if (/^\d{1,4}$/.test(text.trim())) onChange(Math.min(COUNT_MAX, Number(text)));
  };
  const cell = (on: boolean) =>
    cn("focusable min-h-12 rounded-[var(--r-md)] border font-display font-bold", on ? "border-[#54D98A] bg-[#1D3527] text-[#8FEDB5]" : "border-[var(--line-strong)] bg-[var(--surface-2)] hover:bg-[var(--surface-hover)]");
  return (
    <div role="group" aria-label={`Сколько штук: ${label}`} className="grid grid-cols-[repeat(4,minmax(0,1fr))_minmax(0,1.6fr)] gap-1.5">
      {QUICK.map((n) => (
        <button key={n} type="button" aria-pressed={value === n} onClick={() => onChange(n)} className={cn(cell(value === n), "text-[17px]")}>
          {n}
        </button>
      ))}
      {typing ? (
        <input
          autoFocus
          inputMode="numeric"
          maxLength={4}
          defaultValue={other ? String(value) : ""}
          aria-label={`Другое количество: ${label}`}
          onFocus={(e) => e.target.select()}
          onBlur={(e) => enter(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Enter") e.currentTarget.blur();
            if (e.key === "Escape") setTyping(false);
          }}
          className="focusable min-h-12 w-full min-w-0 rounded-[var(--r-md)] border border-[var(--accent)] bg-[var(--surface)] text-center font-display text-[17px] font-bold"
        />
      ) : (
        <button type="button" aria-pressed={other} onClick={() => setTyping(true)} className={cn(cell(other), other ? "text-[17px]" : "text-[14px]")}>
          {other ? value : "Другое"}
        </button>
      )}
    </div>
  );
}

interface Props {
  line: CountLine;
  counted: Counted | null;
  onCount(n: number): void;
  onChange(next: Counted): void;
  onClear(): void;
}

export function CountRow({ line, counted, onCount, onChange, onClear }: Props) {
  return (
    <li id={`count-${line.goods}`} className={cn("panel flex scroll-mt-20 flex-col gap-3 p-3 md:p-4", counted && "border-[#2F5A41]")}>
      <div className="flex items-start gap-3">
        <Image imageKey={line.picture} alt="" size={200} className="h-16 w-16 shrink-0 rounded-[var(--r-md)]" />
        <div className="min-w-0 flex-1">
          <b className="block break-words text-[14px] font-semibold leading-snug md:text-[15px]">{line.title}</b>
          {line.variant && <span className="block text-[13px] text-[var(--text-muted)]">{line.variant}</span>}
          {line.added && <span className="block text-[12px] text-[#F6B84B]">Добавлено вручную</span>}
          {counted && <span className="mt-0.5 block text-[12px] text-[#54D98A]">Насчитано {units(counted.counted)}</span>}
        </div>
        {(counted || line.added) && (
          <button
            type="button"
            onClick={onClear}
            aria-label={line.added ? `Убрать: ${line.title}` : `Стереть число: ${line.title}`}
            className="focusable grid h-10 w-10 shrink-0 place-items-center rounded-[var(--r-md)] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:h-11 pointer-coarse:w-11"
          >
            {line.added ? <X className="h-4 w-4" /> : <Undo2 className="h-4 w-4" />}
          </button>
        )}
      </div>
      <UnitButtons value={counted?.counted ?? null} label={line.title} onChange={onCount} />
      {counted && counted.counted > 0 && <Details line={line} counted={counted} onChange={onChange} />}
    </li>
  );
}

/** Брак и метки поставщика: нужны редко, поэтому появляются только у посчитанного. */
function Details({ line, counted, onChange }: { line: CountLine; counted: Counted; onChange(next: Counted): void }) {
  const [broken, setBroken] = useState(false);
  const marked = Object.values(counted.marked).reduce((a, b) => a + b, 0);
  return (
    <div className="flex flex-col gap-2 text-[13px]">
      {broken || counted.damaged > 0 ? (
        <div className="flex items-center justify-between gap-3">
          <span>Из них брак</span>
          <QtyStepper size="sm" min={0} max={counted.counted} value={counted.damaged} onChange={(damaged) => onChange({ ...counted, damaged })} decreaseLabel="Меньше брака" increaseLabel="Больше брака" />
        </div>
      ) : (
        <button type="button" onClick={() => setBroken(true)} className="focusable min-h-9 self-start rounded-[var(--r-sm)] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
          Есть брак
        </button>
      )}
      {line.marks.length > 1 && (
        <>
          <span className="text-[var(--text-muted)]">Если на вещах есть метки поставщика, укажите, сколько каких</span>
          {line.marks.map((m) => {
            const n = counted.marked[m.lineId] ?? 0;
            return (
              <div key={m.lineId} className="flex items-center justify-between gap-3">
                <span className="min-w-0 break-words">{m.words}</span>
                <QtyStepper
                  size="sm"
                  min={0}
                  max={counted.counted - marked + n}
                  value={n}
                  onChange={(next) => onChange({ ...counted, marked: withMark(counted.marked, m.lineId, next) })}
                  decreaseLabel={`Меньше: ${m.words}`}
                  increaseLabel={`Больше: ${m.words}`}
                />
              </div>
            );
          })}
        </>
      )}
    </div>
  );
}

function withMark(marked: Record<string, number>, lineId: string, n: number): Record<string, number> {
  const rest = Object.fromEntries(Object.entries(marked).filter(([id]) => id !== lineId));
  return n > 0 ? { ...rest, [lineId]: n } : rest;
}
