"use client";

/** Заказы для отзыва. Уже показанный заказ с экрана не пропадает, когда в нём всё оценено: на нём видно промокод. */
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import type { OrderReviews } from "@shop/core/types";
import type { ReviewApi } from "./api";
import { reviewKeys } from "./keys";
import { mergeOrders, withFinished } from "./order-draft";

export interface ReviewOrdersOptions {
  api: Pick<ReviewApi, "orders">;
  /** Один заказ; без него — все. */
  orderId?: string;
  /** Язык названий, если он входит в ключ кэша (сайт). */
  locale?: string;
  enabled?: boolean;
}

export function useReviewOrders({ api, orderId, locale, enabled }: ReviewOrdersOptions) {
  const qc = useQueryClient();
  const queryKey = reviewKeys.orders(orderId, locale);
  const load = async () => {
    const fresh = await api.orders(orderId);
    return orderId ? fresh : withFinished(fresh, qc.getQueryData<OrderReviews[]>(queryKey) ?? [], (id) => api.orders(id));
  };
  const query = useQuery({ queryKey, queryFn: load, enabled });
  const [shown, setShown] = useState<{ from?: OrderReviews[]; orders: OrderReviews[] }>({ orders: [] });
  if (query.data && query.data !== shown.from) setShown({ from: query.data, orders: mergeOrders(shown.orders, query.data) });

  /** Заказ изменился (отзывы ушли): показать его сразу и обновить остальные списки. */
  function changed(order: OrderReviews) {
    qc.setQueriesData<OrderReviews[]>({ queryKey: reviewKeys.ordersAll }, (list) => list?.map((o) => (o.orderId === order.orderId ? order : o)));
    void qc.invalidateQueries({ queryKey: reviewKeys.allMine });
    void qc.invalidateQueries({ queryKey: reviewKeys.bonuses });
    order.lines.forEach((l) => void qc.invalidateQueries({ queryKey: reviewKeys.product(l.productId) }));
  }

  return { query, orders: shown.orders, changed };
}
