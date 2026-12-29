"use client";

/** Товар не приедет: вся поставка, весь её остаток или одна строка. Ничего не записывается до последней кнопки. */
import { useState } from "react";
import { Skeleton } from "@/components/ui/Skeleton";
import { errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { plural, units } from "../../model/format";
import type { SupplyCancelPreview } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useCancelPreview, useOrderActions } from "../../queries/order";
import { Choice, type ChoiceOption } from "../common/Choice";
import { ReasonField } from "../common/ReasonField";
import { GoodsRow } from "./GoodsRow";

const REASONS = ["Продавец не отправил", "У продавца нет в наличии", "Посылка потерялась"];

const MONEY: readonly ChoiceOption<"back" | "lost">[] = [
  { value: "back", title: "Продавец вернул", note: "Уберём их из закупки" },
  { value: "lost", title: "Не вернул", note: "Запишем как потерю этой поставки" },
];
const QUEUE: readonly ChoiceOption<"KEEP" | "CLOSE">[] = [
  { value: "KEEP", title: "Оставить в очереди", note: "Место сохранится до следующей поставки" },
  { value: "CLOSE", title: "Закрыть очередь", note: "Покупатели получат сообщение, что товар не приедет" },
];

/** @param lineIds пусто — всё, чего ещё ждём */
export function CancelSheet({ lineIds, onClose }: { lineIds: string[]; onClose(): void }) {
  const { view } = useDesk();
  const [sent, setSent] = useState(false);
  const preview = useCancelPreview(lineIds, sent);
  const whole = preview.data?.whole ?? (lineIds.length === 0 && view.sums.received === 0);
  return (
    <Modal open onClose={onClose} title={whole ? "Отменить поставку?" : lineIds.length > 0 ? "Не приедет?" : "Остальное не приедет?"} size="dialog" backClose="supply-cancel">
      {preview.data ? (
        <Seen preview={preview.data} lineIds={lineIds} fetching={preview.isFetching} onSent={setSent} onDone={onClose} />
      ) : preview.isError ? (
        <div className="flex flex-wrap items-center justify-between gap-2 text-[14px]">
          <span role="alert">{errorMessage(preview.error, undefined, "Не удалось проверить")}</span>
          <Button onClick={() => void preview.refetch()}>Повторить</Button>
        </div>
      ) : (
        <Skeleton className="h-[260px] w-full" />
      )}
    </Modal>
  );
}

function Seen({ preview: p, lineIds, fetching, onSent, onDone }: { preview: SupplyCancelPreview; lineIds: string[]; fetching: boolean; onSent(sent: boolean): void; onDone(): void }) {
  const { busy, cancel } = useOrderActions();
  const [money, setMoney] = useState<"back" | "lost" | null>(null);
  const [queue, setQueue] = useState<"KEEP" | "CLOSE" | null>(null);
  const [reason, setReason] = useState("");
  // Пока окно открыто, очередь могла измениться: прежний ответ считается, только если он ещё возможен.
  const answer = queue !== null && p.choices.includes(queue) ? queue : null;
  const ready = !fetching && reason.trim() !== "" && (p.whole || money !== null) && (p.choices.length === 0 || answer !== null);
  const say = async () => {
    onSent(true);
    if (await cancel({ lineIds, queue: answer, lost: !p.whole && money === "lost", reason: reason.trim() }, p.token)) {
      toast.success(p.whole ? "Поставка отменена" : "Больше не ждём этот товар");
      onDone();
    } else onSent(false);
  };
  return (
    <div className="flex flex-col gap-4 text-[14px] leading-snug">
      <About preview={p} />
      {!p.whole && <Choice question={`Что с деньгами за ${units(p.rows.reduce((n, r) => n + r.units, 0))}?`} options={MONEY} value={money} onChange={(v) => setMoney(v)} />}
      {p.choices.length > 0 && (
        <Choice
          question={`${p.people} ${plural(p.people, "человек ждёт", "человека ждут", "человек ждут")} товар. Что с очередью?`}
          options={QUEUE.filter((o) => p.choices.includes(o.value))}
          value={answer}
          onChange={(v) => setQueue(v)}
        />
      )}
      <ReasonField reasons={REASONS} value={reason} onChange={setReason} />
      <Button variant="danger" size="lg" className="min-h-[52px] w-full" disabled={!ready} loading={busy} onClick={() => void say()}>
        {p.whole ? "Отменить поставку" : "Больше не ждать"}
      </Button>
    </div>
  );
}

function About({ preview: p }: { preview: SupplyCancelPreview }) {
  return (
    <div className="flex flex-col gap-2">
      {p.whole && <p className="text-[var(--text-muted)]">На склад ничего не приходило, остатки не изменятся.</p>}
      <ul className="panel divide-y divide-[var(--line)] px-3">
        {p.rows.map((r) => (
          <GoodsRow key={r.goods} goods={r} note={r.held > 0 ? `Отложено покупателям: ${r.held}. Эти штуки уже на складе` : r.elsewhere && r.people > 0 ? "Этот товар ещё едет в другой поставке, очередь сохранится" : null}>
            {units(r.units)}
          </GoodsRow>
        ))}
      </ul>
      {p.expenses && <p className="text-[#F4CA83]">У поставки есть расходы. Они останутся в ней.</p>}
    </div>
  );
}
