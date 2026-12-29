"use client";

import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { costingApi, procurementKeys } from "@/features/procurement";
import { hasErrorCode } from "@shop/core/errors";
import { QUERY_PRESETS } from "@shop/core/query";
import { nowMs } from "@shop/core/time";
import { useApiMutation } from "@shop/ui/mutation";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import { commandKey } from "../lanes";
import { refreshIn } from "../model/receipt";
import type { SupplyOldPrice } from "../model/types";

export function useOldStock(enabled: boolean) {
  return useQuery({ queryKey: supplyKeys.oldStock(), queryFn: suppliesApi.oldStock, enabled, ...QUERY_PRESETS.list });
}

export function useOldPricesPreview(prices: SupplyOldPrice[], paused: boolean) {
  return useQuery({
    queryKey: supplyKeys.oldPrices(prices),
    queryFn: () => suppliesApi.previewOldPrices(prices),
    enabled: prices.length > 0 && !paused,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expiresAt ?? null, nowMs()),
  });
}

/** Записать цены: все или ни одной. Повтор после обрыва связи идёт с тем же ключом и второй раз ничего не пишет. */
export function useWriteOldPrices(onDone: () => void) {
  const client = useQueryClient();
  const [command, setCommand] = useState({ of: "", key: "" });
  const write = useApiMutation({
    mutationFn: ({ body, key }: { body: { prices: SupplyOldPrice[]; reason?: string; token: string }; key: string }) => suppliesApi.writeOldPrices(body, key),
    invalidate: [supplyKeys.oldStock(), procurementKeys.costingRoot(), procurementKeys.report()],
    success: "Закупка записана",
    errorFallback: "Не получилось записать закупку",
    onSuccess: onDone,
    onError: (e) => {
      if (hasErrorCode(e, "LOT_CHANGED") || hasErrorCode(e, "PREVIEW_CHANGED")) void client.invalidateQueries({ queryKey: supplyKeys.oldStock() });
    },
  });
  const send = (prices: SupplyOldPrice[], reason: string, token: string) => {
    const body = { prices, reason: reason.trim() || undefined, token };
    const of = JSON.stringify(body);
    const key = command.of === of ? command.key : commandKey();
    setCommand({ of, key });
    write.mutate({ body, key });
  };
  return { busy: write.isPending, send };
}

/** Подогнать партии под число на складе — для товаров, у которых они разошлись. */
export function useAlignLots() {
  return useApiMutation({
    mutationFn: () => costingApi.reconcile(),
    invalidate: [supplyKeys.oldStock(), procurementKeys.costingRoot()],
    errorFallback: "Не получилось выровнять партии",
  });
}
