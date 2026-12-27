"use client";

/**
 * Рекламная метка заказа. Карточки спрашивают каждая про себя, а на сервер уходит один запрос на пачку: доска показывает
 * сотни заказов. Отдельно от доски: она и так самый тяжёлый запрос, а без метки заказ виден целиком.
 */
import { QUERY_PRESETS } from "@shop/core/query";
import { useQuery } from "@tanstack/react-query";
import { orderApi, type AdMark } from "../api";
import { orderKeys } from "../keys";
import { createBatcher } from "../model/batcher";

/** 50 UUID ≈ 1,9 КБ адреса: далеко от предела в 8 КБ. */
const marks = createBatcher<AdMark>((ids) => orderApi.adMarks(ids), (m) => m.orderId, 50);

export function useAdMark(orderId: string | undefined): AdMark | null {
  const q = useQuery({
    queryKey: orderKeys.adMark(orderId),
    queryFn: () => marks(orderId as string),
    enabled: !!orderId,
    staleTime: QUERY_PRESETS.static.staleTime,
    retry: false,
  });
  return q.data ?? null;
}
