"use client";

import { QUERY_PRESETS } from "@shop/core/query";
import { useApiMutation } from "@shop/ui/mutation";
import { useQuery } from "@tanstack/react-query";
import { cashierApi, sellerApi } from "./api";
import { sellerKeys } from "./keys";
import type { MovedOrders, SellerPlan, SellerRule } from "./model/types";

export function useSellersOverview() {
  return useQuery({ queryKey: sellerKeys.overview(), queryFn: sellerApi.overview });
}

export function useSellerOptions() {
  return useQuery({ queryKey: sellerKeys.options(), queryFn: sellerApi.options, staleTime: QUERY_PRESETS.list.staleTime });
}

export function useCashiers() {
  return useQuery({ queryKey: sellerKeys.cashiers(), queryFn: cashierApi.list, retry: false });
}

/** Любая правка меняет и готовность ФОПа, и его цифры. */
const AFTER = [sellerKeys.all()];

export function useSetRule() {
  return useApiMutation({
    mutationFn: (v: { rule: SellerRule; reserveMinor: number }) => sellerApi.setRule(v.rule, v.reserveMinor),
    invalidate: AFTER,
    success: "Правило сохранено",
    errorFallback: "Не удалось сохранить правило",
  });
}

export function useSetPlan(id: string, onDone: () => void) {
  return useApiMutation({
    mutationFn: (plan: SellerPlan) => sellerApi.setPlan(id, plan),
    invalidate: AFTER,
    success: "Сохранено",
    errorFallback: "Не удалось сохранить",
    onSuccess: onDone,
  });
}

/** Передать все заказы без ТТН: списки заказов показывают ФОП, поэтому перечитываются и они. */
export function useMoveOrders(from: string, onDone: (r: MovedOrders) => void) {
  return useApiMutation({
    mutationFn: (to: string) => sellerApi.moveOrders(from, to),
    invalidate: [sellerKeys.all(), ["order"], ["dispatch"], ["np"]],
    errorFallback: "Не удалось передать заказы",
    onSuccess: onDone,
  });
}

/** Передать один заказ; карточку и списки перечитывает она сама. */
export function useChangeOrderSeller(orderId: string, onDone: () => void) {
  return useApiMutation({
    mutationFn: (sellerId: string) => sellerApi.changeOrder(orderId, sellerId),
    invalidate: [sellerKeys.all(), ["np"]],
    success: "Заказ передан",
    errorFallback: "Не удалось передать заказ",
    onSuccess: onDone,
  });
}

export function useCheckCashier(sellerId: string) {
  return useApiMutation({ mutationFn: () => cashierApi.check(sellerId), errorFallback: "Не удалось проверить кассу" });
}

export function useSetTaxCodes(sellerId: string, onDone: () => void) {
  return useApiMutation({
    mutationFn: (codes: string) => cashierApi.setTaxCodes(sellerId, codes),
    invalidate: AFTER,
    success: "Коды сохранены",
    errorFallback: "Не удалось сохранить коды",
    onSuccess: onDone,
  });
}

interface StepUp {
  onDone: () => void;
  onFail: (e: unknown) => void;
}

/** Токен кассы меняется только с кодом 2FA; ошибку показывает само окно, рядом с полем. */
export function useSetCashierToken(sellerId: string, h: StepUp) {
  return useApiMutation({
    mutationFn: (v: { token: string; code: string }) => cashierApi.setToken(sellerId, v.token, v.code),
    invalidate: AFTER,
    success: "Касса подключена",
    toastOnError: false,
    onSuccess: h.onDone,
    onError: h.onFail,
  });
}

export function useEraseCashier(sellerId: string, h: StepUp) {
  return useApiMutation({
    mutationFn: (code: string) => cashierApi.erase(sellerId, code),
    invalidate: AFTER,
    success: "Токен кассы стёрт",
    toastOnError: false,
    onSuccess: h.onDone,
    onError: h.onFail,
  });
}
