"use client";

import { STALE_TIME } from "@shop/core/query";
import { keepPreviousData, useQuery, useQueryClient } from "@tanstack/react-query";
import { searchApi } from "./api";
import { searchKeys } from "./keys";
import { MIN_QUERY, normalizeQuery } from "./model/hits";

/** Заказы, товары и покупатели для палитры Ctrl+K; не спрашивает, пока запрос короче двух символов. */
export function useAdminSearch(raw: string) {
  const q = normalizeQuery(raw);
  return useQuery({
    queryKey: searchKeys.find(q),
    queryFn: () => searchApi.find(q),
    enabled: q.length >= MIN_QUERY,
    staleTime: STALE_TIME.quick,
    placeholderData: keepPreviousData,
  });
}

/** Разовый поиск по нажатию (номер заказа в чате); ответ ложится в тот же кэш, что и палитра. */
export function useAdminSearchOnce() {
  const qc = useQueryClient();
  return (raw: string) => {
    const q = normalizeQuery(raw);
    return qc.fetchQuery({ queryKey: searchKeys.find(q), queryFn: () => searchApi.find(q), staleTime: STALE_TIME.quick });
  };
}
