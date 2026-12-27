"use client";

import { useFinanceAccess } from "@/features/procurement";
import { useApiMutation } from "@shop/ui/mutation";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { marketingApi } from "./api";
import { marketingKeys } from "./keys";
import type { AdPeriod } from "./model/period";
import type { AdLink, AdLinkInput, AdLinkPatch, AdSpendInput } from "./model/types";

export function useAdLinks() {
  return useQuery({ queryKey: marketingKeys.links(), queryFn: marketingApi.links });
}

export function useAdReport(p: AdPeriod) {
  return useQuery({ queryKey: marketingKeys.report(p), queryFn: () => marketingApi.report(p), placeholderData: keepPreviousData });
}

/** Деньги видит только финансист: остальным запрос не уходит, `data` пуст. */
export function useAdMoney(p: AdPeriod, enabled = true) {
  const finance = useFinanceAccess();
  const q = useQuery({
    queryKey: marketingKeys.moneyOf(p),
    queryFn: () => marketingApi.money(p),
    enabled: finance && enabled,
    placeholderData: keepPreviousData,
  });
  return { ...q, finance };
}

export function useAdOrders(code: string, p: AdPeriod) {
  return useQuery({ queryKey: marketingKeys.orders(code, p), queryFn: () => marketingApi.orders(code, p) });
}

export function useCreateAdLink(onCreated: (l: AdLink) => void) {
  return useApiMutation({
    mutationFn: (body: AdLinkInput) => marketingApi.create(body),
    invalidate: [marketingKeys.all()],
    errorFallback: "Не удалось создать ссылку",
    onSuccess: onCreated,
  });
}

export function useUpdateAdLink(onDone?: () => void) {
  return useApiMutation({
    mutationFn: (v: { code: string; patch: AdLinkPatch }) => marketingApi.update(v.code, v.patch),
    invalidate: [marketingKeys.links()],
    success: (_l, v) => (v.patch.archived === undefined ? "Сохранено" : v.patch.archived ? "Ссылка в архиве, переходы считаются дальше" : "Ссылка возвращена"),
    errorFallback: "Не удалось сохранить",
    onSuccess: onDone,
  });
}

export function useSaveSpend(code: string, onDone: () => void) {
  return useApiMutation({
    mutationFn: (body: AdSpendInput) => marketingApi.putSpend(code, body),
    invalidate: [marketingKeys.money()],
    success: "Расход сохранён",
    errorFallback: "Не удалось сохранить расход",
    onSuccess: onDone,
  });
}

export function useRemoveSpend(code: string) {
  return useApiMutation({
    mutationFn: (date: string) => marketingApi.removeSpend(code, date),
    invalidate: [marketingKeys.money()],
    success: "Расход удалён",
    errorFallback: "Не удалось удалить расход",
  });
}
