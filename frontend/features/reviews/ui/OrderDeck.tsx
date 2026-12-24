"use client";

import type { OrderReviews } from "@shop/core/types";
import { OrderReviewDeck } from "@shop/customer/review/deck";
import { useDeckKit } from "./deck-kit";

/** Reviews of one order, on the order page. */
export function OrderDeck({ order, onChanged }: { order: OrderReviews; onChanged: (order: OrderReviews) => void }) {
  return <OrderReviewDeck order={order} kit={useDeckKit()} onChanged={onChanged} />;
}
