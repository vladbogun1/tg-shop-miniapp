"use client";

import { QUERY_PRESETS } from "@shop/core/query";
import { toast } from "@shop/ui/toast";
import { useApiMutation } from "@shop/ui/mutation";
import { useQuery } from "@tanstack/react-query";
import { catalogKeys } from "@/features/catalog";
import { isAuthenticated } from "@/lib/session";
import { costingApi, preordersApi } from "./api";
import { procurementKeys } from "./keys";
import { releaseSummary, sumReleases } from "./model/demand";
import type { Demand, ProductCost } from "./model/types";

const DEMAND_STALE_MS = 60_000;

/** «Чего ждут» — один запрос на экран «Поставки», список товаров и карточку товара. */
export function useDemand(enabled = true) {
  return useQuery({
    queryKey: procurementKeys.demand(),
    queryFn: preordersApi.demand,
    enabled: enabled && isAuthenticated(),
    staleTime: DEMAND_STALE_MS,
    retry: false,
  });
}

/** Себестоимость товара; undefined — нет права «Финансы», не загружено или не нужно (новый товар). */
export function useProductCost(productId: string | null | undefined, enabled = true): ProductCost | undefined {
  const finance = useFinanceAccess();
  const q = useQuery({
    queryKey: procurementKeys.product(productId as string),
    queryFn: () => costingApi.product(productId as string),
    enabled: finance && enabled && !!productId,
    staleTime: QUERY_PRESETS.list.staleTime,
    retry: false,
  });
  return finance ? q.data : undefined;
}

/** May the caller see money. Until the answer arrives (or on error) — no: money blocks stay hidden. */
export function useFinanceAccess(): boolean {
  const q = useQuery({
    queryKey: procurementKeys.access(),
    queryFn: costingApi.access,
    enabled: isAuthenticated(),
    staleTime: QUERY_PRESETS.static.staleTime,
    retry: false,
  });
  return q.data?.finance === true;
}

/** Очередь по товару (все варианты). */
export function useProductSubscribers(productId: string, enabled: boolean) {
  return useQuery({
    queryKey: procurementKeys.productSubs(productId),
    queryFn: () => preordersApi.productSubscribers(productId),
    enabled,
  });
}

export function useRemoveSubscriber() {
  return useApiMutation({
    mutationFn: (id: number) => preordersApi.removeSubscriber(id),
    invalidate: [procurementKeys.preordersRoot()],
    success: "Убран из очереди",
    errorFallback: "Не удалось убрать",
  });
}

/** Раздать брони по строкам «Чего ждут»: одна строка — один запрос, результаты суммируются. */
export function useReleaseDemand() {
  return useApiMutation({
    mutationFn: async (rows: Pick<Demand, "productId" | "variantId">[]) => {
      const results = [];
      for (const r of rows) results.push(await preordersApi.release(r.productId, r.variantId ?? null));
      return sumReleases(results);
    },
    invalidate: [procurementKeys.preordersRoot(), catalogKeys.productsRoot()],
    errorFallback: "Не удалось раздать брони",
    onSuccess: (res) => {
      (res.heldPeople > 0 ? toast.success : toast.info)(releaseSummary(res));
    },
  });
}
