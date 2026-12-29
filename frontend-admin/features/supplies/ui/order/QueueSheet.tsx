"use client";

/** Кто ждёт товары поставки: по товарам, в порядке очереди. */
import { useState } from "react";
import { Skeleton } from "@/components/ui/Skeleton";
import { errorMessage } from "@shop/core/errors";
import { formatShortDateTime } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { units } from "../../model/format";
import type { SupplySubscriber } from "../../model/types";
import { useOrderActions, useSupplyQueue } from "../../queries/order";
import { ReasonField } from "../common/ReasonField";

const REASON_MAX = 150;
const REASONS = ["Покупатель передумал", "Не отвечает"];
const OPEN: readonly SupplySubscriber["status"][] = ["WAITING", "HELD", "NOTIFIED"];

export function QueueSheet({ onClose }: { onClose(): void }) {
  const queue = useSupplyQueue();
  const [leaving, setLeaving] = useState<SupplySubscriber | null>(null);
  const people = (queue.data ?? []).filter((s) => OPEN.includes(s.status));
  const goods = [...new Set(people.map(nameOf))];
  return (
    <Modal open onClose={onClose} title="Очередь" size="dialog" backClose="supply-queue">
      {queue.isError && !queue.data ? (
        <div className="flex flex-wrap items-center justify-between gap-2 text-[14px]">
          <span role="alert">{errorMessage(queue.error, undefined, "Не удалось загрузить очередь")}</span>
          <Button onClick={() => void queue.refetch()}>Повторить</Button>
        </div>
      ) : !queue.data ? (
        <Skeleton className="h-[200px] w-full" />
      ) : leaving ? (
        <Leaving person={leaving} onDone={() => setLeaving(null)} />
      ) : (
        <div className="flex flex-col gap-4">
          {people.length === 0 && <p className="py-4 text-center text-[14px] text-[var(--text-muted)]">Никто не ждёт</p>}
          {goods.map((g) => (
            <section key={g}>
              <h3 className="text-[14px] font-semibold leading-snug">{g}</h3>
              <ul className="divide-y divide-[var(--line)]">
                {people
                  .filter((s) => nameOf(s) === g)
                  .map((s) => (
                    <li key={s.id} className="flex min-h-14 items-center justify-between gap-3 py-2 text-[14px] leading-snug">
                      <span className="min-w-0">
                        <span className="block break-words">{s.name ?? s.username ?? "Покупатель"}</span>
                        <span className="text-[13px] text-[var(--text-muted)]">{standing(s)}</span>
                      </span>
                      <Button variant="ghost" className="min-h-11 shrink-0" onClick={() => setLeaving(s)}>
                        Убрать
                      </Button>
                    </li>
                  ))}
              </ul>
            </section>
          ))}
        </div>
      )}
    </Modal>
  );
}

const nameOf = (s: SupplySubscriber) => [s.productTitle, s.variantName].filter(Boolean).join(" · ");

function standing(s: SupplySubscriber): string {
  const place = s.status === "HELD" ? (s.holdUntil ? `Бронь до ${formatShortDateTime(s.holdUntil)}` : "Бронь") : s.status === "NOTIFIED" ? "Сообщили о приезде" : s.position ? `${s.position}-е место` : "В очереди";
  return [place, units(s.qty), s.botBlocked && "не получает сообщения"].filter(Boolean).join(" · ");
}

function Leaving({ person, onDone }: { person: SupplySubscriber; onDone(): void }) {
  const [reason, setReason] = useState("");
  const { busy, removeFromQueue } = useOrderActions();
  const remove = async () => {
    if (!(await removeFromQueue(person.id, reason.trim()))) return;
    toast.success("Убрали из очереди");
    onDone();
  };
  return (
    <div className="flex flex-col gap-4 text-[14px] leading-snug">
      <p>
        <b>{person.name ?? person.username ?? "Покупатель"}</b> больше не будет ждать: {nameOf(person)}.
      </p>
      <ReasonField reasons={REASONS} max={REASON_MAX} value={reason} onChange={setReason} />
      <div className="flex flex-wrap gap-2">
        <Button variant="danger" size="lg" className="min-h-[52px] flex-1" disabled={reason.trim() === ""} loading={busy} onClick={() => void remove()}>
          Убрать из очереди
        </Button>
        <Button variant="surface" size="lg" className="min-h-[52px]" disabled={busy} onClick={onDone}>
          Оставить
        </Button>
      </div>
    </div>
  );
}
