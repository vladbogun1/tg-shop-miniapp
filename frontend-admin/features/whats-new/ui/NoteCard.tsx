"use client";

import { ChevronDown } from "lucide-react";
import { useId, useState } from "react";
import { formatDate } from "@shop/core/time";
import { Badge } from "@/components/ui/Badge";
import { cn } from "@/lib/cn";
import { AREA_LABEL, noteAreas, type ReleaseNote } from "../model/note";
import { NoteBody } from "./NoteBody";

/** Одно обновление: заголовок виден всегда, подробности раскрываются (последнее и новые — открыты сразу). */
export function NoteCard({ note, fresh, defaultOpen }: { note: ReleaseNote; fresh: boolean; defaultOpen: boolean }) {
  const [open, setOpen] = useState(defaultOpen);
  const bodyId = useId();
  return (
    <article className="card" data-testid="release-note">
      <h2>
        <button
          type="button"
          onClick={() => setOpen((v) => !v)}
          aria-expanded={open}
          aria-controls={bodyId}
          className="flex w-full items-start gap-3 rounded-[var(--r-lg)] p-4 text-left hover:bg-[var(--surface-hover)] lg:px-5"
        >
          <span className="min-w-0 flex-1">
            <span className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[13px] text-[var(--text-muted)]">
              {/* Дата без времени: в поясе UTC, иначе западнее Гринвича она съехала бы на день. */}
              <span>{formatDate(note.releasedOn, undefined, "UTC")}</span>
              <span className="tabular-nums">{note.version}</span>
              {fresh && <Badge tone="accent">Новое</Badge>}
            </span>
            <span className="mt-1 block break-words text-[17px] font-bold leading-snug text-[var(--ink)]">{note.title}</span>
            {!open && (
              <span className="mt-1 block text-[13px] text-[var(--text-muted)]">{noteAreas(note).map((a) => AREA_LABEL[a]).join(", ")}</span>
            )}
          </span>
          <ChevronDown className={cn("mt-1 h-5 w-5 shrink-0 text-[var(--text-muted)] transition-transform", open && "rotate-180")} aria-hidden />
        </button>
      </h2>
      <div id={bodyId} hidden={!open} className="px-4 pb-5 pt-1 lg:px-5">
        <NoteBody note={note} />
      </div>
    </article>
  );
}
