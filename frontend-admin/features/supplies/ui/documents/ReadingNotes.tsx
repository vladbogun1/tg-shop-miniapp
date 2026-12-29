"use client";

import { useQuery } from "@tanstack/react-query";
import { FileDiff, RotateCw, ScanLine, TriangleAlert } from "lucide-react";
import { useState, type ReactNode } from "react";
import { CenterSpinner } from "@/components/ui/Spinner";
import { QUERY_PRESETS } from "@shop/core/query";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { Modal } from "@shop/ui/overlay";
import { suppliesApi } from "../../api";
import { supplyKeys } from "../../keys";
import { FIELD_LABEL, typedNumber, whyReading } from "../../model/format";
import type { ReadingCommand, SupplyField, SupplyOrder } from "../../model/types";
import { useDesk } from "../../queries/desk";

/** Команда чтению; одна и та же команда дважды ничего не портит, поэтому её можно повторить самому. */
export function useReading() {
  const desk = useDesk();
  return (action: ReadingCommand["action"], documentId: string) => {
    const body = { action, documentId };
    return desk.act(`read:${action}`, body, (head) => suppliesApi.read(desk.view.id, body, head), action !== "APPLY");
  };
}

/** Перечитать документы, спросив один раз. Прежние числа действуют, пока человек не выберет новые. */
export function useReread() {
  const read = useReading();
  const confirm = useConfirm();
  return async (documents: string[]) => {
    const ok = await confirm({ title: "Перечитать скрины?", message: "Исправленное вами останется. Если новое чтение даст другие числа, сначала покажем, что изменилось.", confirmLabel: "Перечитать" });
    if (!ok) return;
    for (const id of documents) if (!(await read("START", id))) return;
  };
}

/** Можно ли читать документ снова: в нём есть скрины, он входит в заказ и сейчас не читается. */
export const rereadable = (o: SupplyOrder) => o.pictures.length > 0 && o.fields.UPLOAD !== "SKIP" && !o.reading?.active;

/** Что сейчас с чтением документов: идёт, прервалось или принесло другие числа. Когда всё прочитано, молчит. */
export function ReadingNotes() {
  const { view } = useDesk();
  const notes = view.orders.filter((o) => o.fields.UPLOAD !== "SKIP" && o.reading && (o.reading.active || o.reading.compare || (o.reading.end !== null && o.reading.end !== "FULL")));
  if (notes.length === 0) return null;
  return (
    <div className="mb-3 flex flex-col gap-2.5">
      {notes.map((o) => (
        <Note key={o.id} order={o} />
      ))}
    </div>
  );
}

function Box({ icon, title, text, children }: { icon: ReactNode; title: string; text: string; children?: ReactNode }) {
  return (
    <section className="panel flex flex-wrap items-center gap-x-4 gap-y-3 p-4">
      <span className="grid h-10 w-10 shrink-0 place-items-center rounded-[var(--r-md)] bg-[var(--surface-3)]">{icon}</span>
      <div className="min-w-0 flex-1 basis-48">
        <b className="block text-[15px]">{title}</b>
        <span className="text-[13px] leading-snug text-[var(--text-muted)]">{text}</span>
      </div>
      {children}
    </section>
  );
}

function Note({ order }: { order: SupplyOrder }) {
  const desk = useDesk();
  const read = useReading();
  const [comparing, setComparing] = useState(false);
  const r = order.reading;
  if (!r) return null;
  if (r.active) {
    return (
      <Box icon={<ScanLine className="h-5 w-5 animate-pulse text-[var(--info)] motion-reduce:animate-none" aria-hidden />} title={`Читаем скрины · готово ${r.done} из ${r.all}`} text="Можно уйти с этой страницы: чтение продолжится">
        {desk.editable && (
          <Button variant="ghost" onClick={() => void read("STOP", order.id)}>
            Остановить
          </Button>
        )}
        <span className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--surface-3)]" role="progressbar" aria-valuemin={0} aria-valuemax={r.all} aria-valuenow={r.done} aria-label="Ход чтения">
          <span className="block h-full origin-left bg-[var(--info)] transition-transform duration-500 motion-reduce:transition-none" style={{ transform: `scaleX(${r.all > 0 ? r.done / r.all : 0})` }} />
        </span>
      </Box>
    );
  }
  if (r.compare) {
    return (
      <Box icon={<FileDiff className="h-5 w-5 text-[var(--warn)]" aria-hidden />} title="Прочитали заново, есть отличия" text="Пока действуют прежние числа. Посмотрите, что изменилось">
        <Button onClick={() => setComparing(true)}>Сравнить</Button>
        {comparing && <Comparison order={order} onClose={() => setComparing(false)} />}
      </Box>
    );
  }
  return (
    <Box
      icon={<TriangleAlert className="h-5 w-5 text-[var(--warn)]" aria-hidden />}
      title={r.end === "PARTLY" ? "Прочитали не всё" : "Чтение остановилось"}
      text={`${r.why.map(whyReading).join(". ") || "Прочитанное сохранено"}. Можно перечитать или продолжить проверку вручную`}
    >
      {desk.editable && (
        <Button icon={<RotateCw className="h-4 w-4" />} onClick={() => void read("START", order.id)}>
          Перечитать
        </Button>
      )}
    </Box>
  );
}

const HIDES = new Set<string>(["CARD_CATEGORY", "CARD_SPECS", "PRODUCT", "CARD"]);

function Comparison({ order, onClose }: { order: SupplyOrder; onClose: () => void }) {
  const desk = useDesk();
  const read = useReading();
  const q = useQuery({ queryKey: supplyKeys.comparison(desk.view.id, order.id), queryFn: () => suppliesApi.comparison(desk.view.id, order.id), ...QUERY_PRESETS.live });
  const decide = async (action: "APPLY" | "KEEP") => {
    if (await read(action, order.id)) onClose();
  };
  const busy = desk.lane.acting !== null;
  return (
    <Modal
      open
      onClose={onClose}
      title="Что изменилось"
      size="lg"
      backClose="supply-comparison"
      footer={
        <>
          <Button disabled={busy} onClick={() => void decide("KEEP")}>
            Оставить прежнее
          </Button>
          <Button disabled={busy || !q.data} onClick={() => void decide("APPLY")}>
            Взять новое
          </Button>
        </>
      }
    >
      {q.isError ? (
        <p className="py-6 text-center text-[14px] text-[var(--text-muted)]">Сравнение не открылось. Закройте окно и попробуйте ещё раз.</p>
      ) : !q.data ? (
        <CenterSpinner label="Сравниваем" />
      ) : (
        <ul className="flex flex-col divide-y divide-[var(--line)]">
          {q.data.differences.map((d, i) => (
            <li key={i} className="py-3 text-[14px]">
              <span className="block text-[13px] text-[var(--text-muted)]">
                {[d.title, d.variant, d.field && FIELD_LABEL[d.field as SupplyField]].filter(Boolean).join(" · ") || "Заказ"}
              </span>
              {d.field && HIDES.has(d.field) ? (
                <b>Изменится</b>
              ) : (
                <span>
                  {d.was ? typedNumber(d.was) : "не было"} → <b>{d.becomes ? typedNumber(d.becomes) : "не будет"}</b>
                </span>
              )}
            </li>
          ))}
          {q.data.differences.length === 0 && <li className="py-3 text-[14px] text-[var(--text-muted)]">Числа и товары те же.</li>}
        </ul>
      )}
      <p className="mt-3 text-[13px] text-[var(--text-muted)]">Исправленное вами останется в обоих случаях.</p>
    </Modal>
  );
}
