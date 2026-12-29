"use client";

import { keepPreviousData, replaceEqualDeep, useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { POLL_INTERVAL, QUERY_PRESETS, STALE_TIME } from "@shop/core/query";
import { suppliesApi } from "../api";
import { preparing } from "../model/card";
import { supplyKeys } from "../keys";
import type { SupplyGroup, SupplyView } from "../model/types";
import { useObjectUrl } from "./object-url";

/** Ответы приходят не по порядку: тот, что старше показанного, его не заменяет. */
function newest(shown: unknown, came: unknown): unknown {
  const was = shown as SupplyView | undefined;
  const now = came as SupplyView;
  if (was && (now.version < was.version || (now.version === was.version && now.readRev < was.readRev))) return was;
  return replaceEqualDeep(shown, came);
}

const working = (v: SupplyView) => v.orders.some((o) => o.reading?.active) || v.cards.some(preparing);

export function useSupplyQuery(id: string) {
  return useQuery({
    queryKey: supplyKeys.one(id),
    queryFn: () => suppliesApi.one(id),
    structuralSharing: newest,
    ...QUERY_PRESETS.live,
    // Пока читаются скрины или готовятся карточки, человек смотрит на ход; иначе ловим правки второго админа.
    refetchInterval: (q) => (q.state.data && working(q.state.data) ? POLL_INTERVAL.reading : POLL_INTERVAL.live),
  });
}

export function useSupplyList(filter: { q: string; group: SupplyGroup; supplier: number | null }) {
  return useInfiniteQuery({
    queryKey: supplyKeys.list(filter),
    queryFn: ({ pageParam }) => suppliesApi.list(filter, pageParam),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
    placeholderData: keepPreviousData,
    ...QUERY_PRESETS.live,
  });
}

export function useSuppliersQuery() {
  return useQuery({ queryKey: supplyKeys.suppliers(), queryFn: suppliesApi.suppliers, ...QUERY_PRESETS.static });
}

/** @param lineId null — ищем по всему магазину, поэтому без слов искать нечего */
export function useCandidates(id: string, lineId: string | null, q: string) {
  return useQuery({
    queryKey: supplyKeys.candidates(id, lineId ?? "", q),
    queryFn: () => suppliesApi.candidates(id, lineId, q),
    enabled: lineId !== null || q !== "",
    placeholderData: keepPreviousData,
    staleTime: STALE_TIME.quick,
  });
}

/** Сервер уменьшает картинку по длинной стороне: этого хватает, чтобы прочитать строку длинного скрина. */
const ORIGINAL_SIDE = 4000;

/** Оригинал скрина; без права «Финансы» его нет — на нём закупочные цены. */
export function useOriginal(id: string, at: { documentId: string; fileId: string } | null, finance: boolean) {
  const query = useQuery({
    queryKey: supplyKeys.picture(id, at?.documentId ?? "", at?.fileId ?? "", ORIGINAL_SIDE),
    queryFn: () => suppliesApi.original(id, at?.documentId ?? "", at?.fileId ?? "", ORIGINAL_SIDE),
    enabled: finance && at !== null,
    retry: false,
    structuralSharing: false,
    ...QUERY_PRESETS.static,
  });
  return { url: useObjectUrl(query.data), failed: query.isError };
}

/** Картинка, загруженная до создания поставки. */
export function useWaitingPicture(fileId: number) {
  const query = useQuery({
    queryKey: supplyKeys.waiting(fileId),
    queryFn: () => suppliesApi.fileContent(fileId),
    retry: false,
    structuralSharing: false,
    ...QUERY_PRESETS.static,
  });
  return useObjectUrl(query.data);
}
