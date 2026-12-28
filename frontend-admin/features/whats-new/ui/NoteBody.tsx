import { ArrowDown, TriangleAlert } from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import { AREA_LABEL, groupItems, type ReleaseItem, type ReleaseNote } from "../model/note";

const TEXT = "whitespace-pre-line break-words text-[14px] leading-relaxed text-[var(--text)]";
const HEADING = "font-display text-[13px] font-bold uppercase tracking-[0.06em]";

/** Развёрнутая запись: вступление, «было / стало», пункты по видам, «обратите внимание». */
export function NoteBody({ note }: { note: ReleaseNote }) {
  return (
    <div className="flex max-w-[72ch] flex-col gap-5">
      <p className={TEXT}>{note.summary}</p>
      {note.before && note.after && <BeforeAfter before={note.before} after={note.after} />}
      {groupItems(note.items).map((g) => (
        <section key={g.kind} aria-label={g.title}>
          <h3 className={`${HEADING} text-[var(--accent-hi)]`}>{g.title}</h3>
          <ul className="mt-2.5 flex flex-col gap-4">
            {g.items.map((i) => (
              <Item key={i.title} item={i} />
            ))}
          </ul>
        </section>
      ))}
      {note.attention.length > 0 && (
        <section
          aria-label="Обратите внимание"
          className="rounded-[var(--r-md)] border border-[color-mix(in_srgb,var(--warn)_35%,transparent)] bg-[color-mix(in_srgb,var(--warn)_8%,transparent)] p-3.5"
        >
          <h3 className={`${HEADING} flex items-center gap-2 text-[var(--warn)]`}>
            <TriangleAlert className="h-4 w-4 shrink-0" aria-hidden />
            Обратите внимание
          </h3>
          <ul className="mt-2 flex list-disc flex-col gap-1.5 pl-5 marker:text-[var(--warn)]">
            {note.attention.map((a) => (
              <li key={a} className={TEXT}>{a}</li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}

function Item({ item }: { item: ReleaseItem }) {
  return (
    <li>
      <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1.5">
        <h4 className="min-w-0 break-words text-[15px] font-semibold leading-snug text-[var(--ink)]">{item.title}</h4>
        {item.areas.map((a) => (
          <Badge key={a}>{AREA_LABEL[a]}</Badge>
        ))}
      </div>
      <p className={`mt-1 ${TEXT} !text-[var(--text-muted)]`}>{item.text}</p>
    </li>
  );
}

function BeforeAfter({ before, after }: { before: string; after: string }) {
  return (
    <div className="grid items-stretch gap-1.5 sm:grid-cols-[1fr_auto_1fr] sm:gap-3">
      <div className="rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] p-3">
        <div className="text-[12px] font-semibold text-[var(--text-muted)]">Было</div>
        <p className={`mt-1 ${TEXT} !text-[var(--text-muted)]`}>{before}</p>
      </div>
      <ArrowDown className="h-5 w-5 place-self-center text-[var(--text-faint)] sm:-rotate-90" aria-hidden />
      <div className="rounded-[var(--r-md)] border border-[color-mix(in_srgb,var(--ok)_40%,transparent)] bg-[color-mix(in_srgb,var(--ok)_8%,transparent)] p-3">
        <div className="text-[12px] font-semibold text-[var(--ok)]">Стало</div>
        <p className={`mt-1 ${TEXT}`}>{after}</p>
      </div>
    </div>
  );
}
