"use client";

import { Button } from "@shop/ui/admin-button";
import { stuck, type PendingEdit } from "../../model/edit-queue";
import { FIELD_LABEL, typedNumber } from "../../model/format";
import { useDesk } from "../../queries/desk";

export const STUCK_ID = "stuck-edits";

function said(e: PendingEdit, value: string): string {
  if (value === "") return "пусто";
  return e.field === "PRODUCT" ? "другой товар" : typedNumber(value);
}

/** Правки, которые без человека дальше не пойдут: поле уже изменил другой админ или сервер отказал. */
export function StuckEdits() {
  const desk = useDesk();
  const edits = stuck(desk.lane.queue);
  if (edits.length === 0) return null;
  return (
    <section id={STUCK_ID} aria-label="Несохранённые правки" className="mb-3 flex scroll-mt-20 flex-col gap-2.5">
      {edits.map((e) => (
        <div key={e.id} role="alert" className="rounded-[var(--r-lg)] border border-[#77542A] bg-[#2A211A] p-4">
          <b className="block text-[14px]">
            {FIELD_LABEL[e.field] ?? "Поле"}: {e.state === "conflict" ? "значение уже изменил другой админ" : (e.message ?? "не сохранилось")}
          </b>
          {e.state === "conflict" && (
            <dl className="mt-3 grid grid-cols-3 gap-3 text-[12px] text-[var(--text-muted)]">
              {(
                [
                  ["Было", e.before],
                  ["Ваше", e.after],
                  ["Сейчас", e.current ?? ""],
                ] as const
              ).map(([name, value]) => (
                <div key={name} className="min-w-0">
                  <dt>{name}</dt>
                  <dd className="mt-0.5 break-words font-display text-[18px] font-bold text-[#FFD18A]">{said(e, value)}</dd>
                </div>
              ))}
            </dl>
          )}
          <div className="mt-3 flex flex-wrap gap-2">
            <Button variant="surface" onClick={() => desk.settle(e.id, true)}>
              {e.state === "conflict" ? "Оставить моё" : "Повторить"}
            </Button>
            <Button variant="ghost" onClick={() => desk.settle(e.id, false)}>
              {e.state === "conflict" ? "Взять то, что сейчас" : "Отменить правку"}
            </Button>
          </div>
        </div>
      ))}
    </section>
  );
}
