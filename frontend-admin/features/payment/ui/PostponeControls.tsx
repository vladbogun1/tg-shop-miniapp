"use client";

import { Button } from "@shop/ui/admin-button";
import { usePostponeMutation } from "../queries";

/** Дни от сегодняшнего момента; сервер принимает 1–30. */
const CHOICES = [
  { days: 1, label: "1 день" },
  { days: 3, label: "3 дня" },
  { days: 7, label: "7 дней" },
  { days: 14, label: "14 дней" },
];

/** «Отложить»: покупатель попросил подождать деньги — сдвигаем срок, чтобы заказ сам не отменился. */
export function PostponeControls({ orderId, postponed, onChanged }: { orderId: string; postponed: boolean; onChanged?: () => void }) {
  const postpone = usePostponeMutation(orderId, onChanged);
  return (
    <div role="group" aria-label="Отложить оплату" className="mb-3 flex flex-wrap items-center gap-1.5">
      <span className="mr-0.5 text-[12.5px] max-sm:w-full text-[var(--text-muted)]">{postponed ? "Ждать ещё, считая от сейчас:" : "Покупатель просит подождать? Отложить на"}</span>
      {CHOICES.map(({ days, label }) => (
        <Button
          key={days}
          size="sm"
          variant="outline"
          loading={postpone.isPending && postpone.variables === days}
          disabled={postpone.isPending}
          onClick={() => postpone.mutate(days)}
        >
          {label}
        </Button>
      ))}
    </div>
  );
}
