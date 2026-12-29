"use client";

/** Предзаказ: можно ли занять товар, который ещё едет, и сколько держать бронь, когда он приедет. */
import { useState } from "react";
import { Skeleton } from "@/components/ui/Skeleton";
import { Toggle } from "@/components/ui/Toggle";
import { errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { QtyStepper } from "@shop/ui/primitives";
import { toast } from "@shop/ui/toast";
import { plural, units } from "../../model/format";
import type { SupplyPreorderPreview, SupplyPreorderTerms } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useOrderActions, usePreorderPreview } from "../../queries/order";
import { Choice } from "../common/Choice";
import { GoodsRow } from "./GoodsRow";

const HOLD_MOST = 168;
const WAYS = [
  { value: "QUEUE_HOLD", title: "По очереди", note: "Кто раньше записался, тому товар и отложим" },
  { value: "ALL_AT_ONCE", title: "Всем сразу", note: "Сообщим всем, купит тот, кто успеет" },
] as const;

const actionText = (was: boolean, will: boolean) => (was === will ? "Сохранить" : will ? "Открыть предзаказ" : "Закрыть предзаказ");
const doneText = (was: boolean, will: boolean) => (was === will ? "Сохранено" : will ? "Предзаказ открыт" : "Предзаказ закрыт");

export function PreorderSheet({ now, onTerm, onQueue, onClose }: { now: SupplyPreorderTerms; onTerm(): void; onQueue(): void; onClose(): void }) {
  const [terms, setTerms] = useState(now);
  const [sent, setSent] = useState(false);
  const preview = usePreorderPreview(terms, sent);
  const { busy, preorder } = useOrderActions();
  const p = preview.data;
  const same = terms.enabled === now.enabled && terms.distribution === now.distribution && terms.holdHours === now.holdHours;
  const token = preview.isFetching ? null : (p?.token ?? null);
  const save = async () => {
    if (token === null) return;
    setSent(true);
    if (await preorder(terms, token)) {
      toast.success(doneText(now.enabled, terms.enabled));
      onClose();
    } else setSent(false);
  };
  return (
    <Modal
      open
      onClose={onClose}
      title="Предзаказ"
      size="dialog"
      backClose="supply-preorder"
      footer={
        <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={same || token === null} loading={busy} onClick={() => void save()}>
          {actionText(now.enabled, terms.enabled)}
        </Button>
      }
    >
      <div className="flex flex-col gap-4 text-[14px] leading-snug">
        <Terms terms={terms} was={now.enabled} onChange={setTerms} />
        {p ? (
          <Seen preview={p} open={terms.enabled} onTerm={onTerm} onQueue={onQueue} />
        ) : preview.isError ? (
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span role="alert">{errorMessage(preview.error, undefined, "Не удалось проверить")}</span>
            <Button onClick={() => void preview.refetch()}>Повторить</Button>
          </div>
        ) : (
          <Skeleton className="h-[160px] w-full" />
        )}
      </div>
    </Modal>
  );
}

function Terms({ terms, was, onChange }: { terms: SupplyPreorderTerms; was: boolean; onChange(next: SupplyPreorderTerms): void }) {
  return (
    <>
      <Toggle checked={terms.enabled} onChange={(enabled) => onChange({ ...terms, enabled })} label="Принимать предзаказы" />
      {!terms.enabled && was && <p className="text-[var(--text-muted)]">Новые записи прекратятся. Те, кто уже в очереди, останутся в ней.</p>}
      {terms.enabled && <Choice question="Когда товар приедет" options={WAYS} value={terms.distribution ?? null} onChange={(distribution) => onChange({ ...terms, distribution })} />}
      {terms.enabled && terms.distribution === "QUEUE_HOLD" && (
        <div className="flex items-center justify-between gap-3">
          <span>Держать бронь, часов</span>
          <QtyStepper min={1} max={HOLD_MOST} value={terms.holdHours} onChange={(holdHours) => onChange({ ...terms, holdHours })} decreaseLabel="Меньше часов" increaseLabel="Больше часов" />
        </div>
      )}
    </>
  );
}

function Seen({ preview: p, open, onTerm, onQueue }: { preview: SupplyPreorderPreview; open: boolean; onTerm(): void; onQueue(): void }) {
  const { view } = useDesk();
  return (
    <>
      {p.refused.length > 0 && (
        <div role="alert" className="flex flex-col items-start gap-2 rounded-[var(--r-lg)] border border-[#77542A] bg-[#2A211A] p-3">
          {p.refused.includes("NO_TERM") && (
            <>
              <span>Покупателям нужно сказать, когда товар приедет.</span>
              <Button className="min-h-11" onClick={onTerm}>
                Указать срок
              </Button>
            </>
          )}
          {p.refused.includes("NOTHING_SHOWN") && <span>Ни один товар ещё не виден на сайте с ценой. Покажите хотя бы один в списке «Что видят покупатели».</span>}
        </div>
      )}
      <ul className="panel divide-y divide-[var(--line)] px-3">
        {p.rows.map((r) => (
          <GoodsRow key={r.goods} goods={r} note={[open && !r.shown && "Не виден на сайте, заказать нельзя", r.people > 0 && `в очереди ${r.people}`].filter(Boolean).join(" · ") || null}>
            {units(r.units)}
          </GoodsRow>
        ))}
      </ul>
      {p.people > 0 && (
        <Button variant="surface" className="min-h-11" onClick={onQueue}>
          Очередь: {p.people} {plural(p.people, "человек", "человека", "человек")}
        </Button>
      )}
      {p.rows.length === 0 && <p className="text-[var(--text-muted)]">В поставке №{view.id} больше нечего ждать.</p>}
    </>
  );
}
