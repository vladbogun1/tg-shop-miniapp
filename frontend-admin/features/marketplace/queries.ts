"use client";

import { QUERY_PRESETS } from "@shop/core/query";
import { useApiMutation } from "@shop/ui/mutation";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { type LinkRequest, marketplaceApi, type RozetkaMode } from "./api";
import { marketplaceKeys } from "./keys";

export function useRozetkaAccount() {
  return useQuery({ queryKey: marketplaceKeys.account(), queryFn: marketplaceApi.account });
}

/** Товары магазина на Розетке — живой запрос к Розетке, только по кнопке/странице. */
export function useRozetkaItems(page: number, enabled: boolean) {
  return useQuery({
    queryKey: marketplaceKeys.items(page),
    queryFn: () => marketplaceApi.items(page),
    enabled,
    retry: false,
    staleTime: QUERY_PRESETS.list.staleTime,
    placeholderData: keepPreviousData,
  });
}

export function useRozetkaListings() {
  return useQuery({ queryKey: marketplaceKeys.listings(), queryFn: marketplaceApi.listings });
}

export function useShadowOrders(state: string | null) {
  return useQuery({ queryKey: marketplaceKeys.orders(state), queryFn: () => marketplaceApi.orders(state), ...QUERY_PRESETS.live });
}

const ALL = [marketplaceKeys.all()] as const;

export function useConnectRozetka() {
  return useApiMutation({
    mutationFn: (v: { username: string; password: string }) => marketplaceApi.connect(v.username, v.password),
    invalidate: ALL,
    success: (a) => `Кабинет подключён: ${a.marketTitle ?? "магазин"}`,
  });
}

export function useCheckRozetka() {
  return useApiMutation({
    mutationFn: () => marketplaceApi.check(),
    invalidate: ALL,
    success: (a) => (a.lastCheckOk ? "Вход в кабинет работает" : undefined),
  });
}

export function useRozetkaSettings() {
  return useApiMutation({
    mutationFn: (v: { mode?: RozetkaMode; commissionBp?: number }) => marketplaceApi.settings(v),
    invalidate: ALL,
    success: "Сохранено",
  });
}

export function useDisconnectRozetka() {
  return useApiMutation({ mutationFn: () => marketplaceApi.disconnect(), invalidate: ALL, success: "Кабинет отключён" });
}

export function useLinkListing() {
  return useApiMutation({ mutationFn: (v: LinkRequest) => marketplaceApi.link(v), invalidate: ALL, success: "Товар привязан" });
}

export function usePauseListing() {
  return useApiMutation({
    mutationFn: (v: { id: number; paused: boolean }) => marketplaceApi.pause(v.id, v.paused),
    invalidate: ALL,
  });
}

export function useExtraMarkup() {
  return useApiMutation({
    mutationFn: (v: { id: number; bp: number }) => marketplaceApi.extraMarkup(v.id, v.bp),
    invalidate: ALL,
    success: "Доплата сохранена",
  });
}

export function useUnlinkListing() {
  return useApiMutation({ mutationFn: (id: number) => marketplaceApi.unlink(id), invalidate: ALL, success: "Привязка снята" });
}
