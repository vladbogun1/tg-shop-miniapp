"use client";

/** Заказы, ждущие отзыва: открыт один, остальные — строкой. Открытый раньше не размонтируется: в нём черновики. */
import { useState } from "react";
import type { OrderReviews } from "@shop/core/types";
import { Button } from "@shop/ui/primitives";
import type { DeckKit } from "./deck-kit";
import { isOpenOrder } from "./order-draft";
import { offerAmount } from "./OrderReviewCoupon";
import { OrderReviewDeck } from "./OrderReviewDeck";

const SHOWN = 4;

function OrderRow({ order, kit, onOpen }: { order: OrderReviews; kit: DeckKit; onOpen: () => void }) {
  const { t, money } = kit;
  const top = order.bonus.steps[order.bonus.steps.length - 1];
  const more = order.lines.length - SHOWN;
  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
      <div className="min-w-0 flex-1 basis-[180px]">
        <div className="flex items-center gap-1.5">
          {order.lines.slice(0, SHOWN).map((l) => (
            <span key={l.orderItemId} className="h-10 w-10 shrink-0 overflow-hidden rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)]">
              {kit.image(l.imageUrl, l.title)}
            </span>
          ))}
          {more > 0 && <span className="text-[13px] font-semibold text-[var(--muted)]">+{more}</span>}
        </div>
        <p className="mt-1.5 text-[13px] text-[var(--muted)]">
          {order.deliveredAt && t("reviews.deck.received", { date: kit.date(order.deliveredAt) })}
          {top && <span className="whitespace-nowrap font-semibold text-[var(--accent-hi)]"> · {t("reviews.deck.worth", { d: offerAmount(top.offer, t, money) })}</span>}
        </p>
      </div>
      <Button size="sm" onClick={onOpen}>
        {t(order.lines.every((l) => l.review) ? "reviews.photos.add" : "reviews.deck.open")}
      </Button>
    </div>
  );
}

export function ReviewOrders({ orders, focus, kit, onChanged }: { orders: OrderReviews[]; focus?: string | null; kit: DeckKit; onChanged: (order: OrderReviews) => void }) {
  const [picked, setPicked] = useState<string | null>(null);
  const [opened, setOpened] = useState<string[]>([]);
  const wanted = picked ?? focus;
  const active = orders.find((o) => o.orderId === wanted) ?? orders[0];
  // Законченный заказ остаётся, пока открыт: на нём «спасибо» и промокод. Строкой его не показываем — оценивать нечего.
  const listed = orders.filter((o) => o === active || isOpenOrder(o));
  return (
    <ul className="flex flex-col gap-3">
      {listed.map((o) => {
        const isActive = o === active;
        return (
          <li key={o.orderId} className="nb p-4">
            {(isActive || opened.includes(o.orderId)) && (
              <div hidden={!isActive}>
                <OrderReviewDeck order={o} kit={kit} onChanged={onChanged} />
              </div>
            )}
            {!isActive && (
              <OrderRow
                order={o}
                kit={kit}
                onOpen={() => {
                  kit.tap?.();
                  setOpened((ids) => [...new Set([...ids, active.orderId, o.orderId])]);
                  setPicked(o.orderId);
                }}
              />
            )}
          </li>
        );
      })}
    </ul>
  );
}
