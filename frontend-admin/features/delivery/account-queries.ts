"use client";

import { useApiMutation } from "@shop/ui/mutation";
import { useQuery } from "@tanstack/react-query";
import { npAccountApi, npWebhookApi } from "./api";
import { deliveryKeys } from "./keys";
import type { SenderConfig } from "./model/types";

export function useNpAccounts() {
  return useQuery({ queryKey: deliveryKeys.accounts(), queryFn: npAccountApi.list, retry: false });
}

/** Любая правка кабинета меняет отправителя «Отправки», предпросмотр ТТН и экран «ФОПы» (ФОП = кабинет НП). */
const AFTER = [deliveryKeys.all(), ["sellers"]];

export function useAddAccount(onDone: () => void) {
  return useApiMutation({
    mutationFn: (body: { name: string; key: string }) => npAccountApi.add(body),
    invalidate: AFTER,
    success: "Кабинет добавлен. Выберите отделения отправки",
    errorFallback: "Не удалось добавить кабинет",
    onSuccess: onDone,
  });
}

export function useRenameAccount(id: string, onDone: () => void) {
  return useApiMutation({
    mutationFn: (name: string) => npAccountApi.rename(id, name),
    invalidate: AFTER,
    success: "Название сохранено",
    errorFallback: "Не удалось переименовать кабинет",
    onSuccess: onDone,
  });
}

export function useChangeAccountKey(id: string, onDone: () => void) {
  return useApiMutation({
    mutationFn: (key: string) => npAccountApi.changeKey(id, key),
    invalidate: AFTER,
    success: "Ключ заменён",
    errorFallback: "Не удалось заменить ключ",
    onSuccess: onDone,
  });
}

export type AccountStep = "select" | "close" | "reopen" | "eraseKey" | "remove" | "loadSender";

const STEP_DONE: Record<AccountStep, string> = {
  select: "Новые заказы теперь отправляет этот кабинет",
  close: "Кабинет закрыт",
  reopen: "Кабинет снова открыт",
  eraseKey: "Ключ стёрт",
  remove: "Кабинет удалён",
  loadSender: "Данные отправителя загружены из кабинета НП",
};

/** Действия без полей: выбрать, закрыть, открыть, стереть ключ, удалить, перечитать отправителя. */
export function useAccountStep(id: string) {
  return useApiMutation({
    mutationFn: (step: AccountStep) => npAccountApi[step](id),
    invalidate: AFTER,
    success: (_r, step) => STEP_DONE[step],
    errorFallback: "Не получилось",
  });
}

export function useSaveSender(id: string) {
  return useApiMutation({
    mutationFn: (cfg: SenderConfig) => npAccountApi.saveSender(id, cfg),
    invalidate: AFTER,
    success: "Отправитель сохранён",
    errorFallback: "Не удалось сохранить отправителя",
  });
}

export function useCheckKey(id: string) {
  return useApiMutation({
    mutationFn: () => npAccountApi.checkKey(id),
    errorFallback: "Не удалось проверить ключ",
    toastOnError: true,
  });
}

// ---- вебхук кабинета ------------------------------------------------------------------------------

export function useWebhookQuery(accountId: string) {
  return useQuery({ queryKey: deliveryKeys.webhook(accountId), queryFn: () => npWebhookApi.status(accountId), retry: false });
}

export function useSubscribeWebhook(accountId: string, onDone: () => void) {
  return useApiMutation({
    mutationFn: (tin: string) => npWebhookApi.subscribe(accountId, tin.trim() || undefined),
    invalidate: [deliveryKeys.webhook(accountId)],
    success: "Подписка оформлена — статусы будут приходить сразу",
    errorFallback: "Не удалось подписаться",
    onSuccess: onDone,
  });
}

export function useUnsubscribeWebhook(accountId: string) {
  return useApiMutation({
    mutationFn: (subscription: string) => npWebhookApi.unsubscribe(accountId, subscription),
    invalidate: [deliveryKeys.webhook(accountId)],
    success: "Подписка удалена",
    errorFallback: "Не удалось удалить подписку",
  });
}
