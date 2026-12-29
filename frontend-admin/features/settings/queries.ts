"use client";

import { QUERY_PRESETS } from "@shop/core/query";
import { useApiMutation } from "@shop/ui/mutation";
import { toast } from "@shop/ui/toast";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { settingsApi, type Relay, type SettingValue } from "./api";
import { settingsKeys } from "./keys";

export function useSettingsQuery() {
  return useQuery({ queryKey: settingsKeys.all(), queryFn: settingsApi.list });
}

/**
 * Текущее значение одной настройки для других экранов, например `useShopSetting("catalog.lowStockQty", 3)`.
 * Пока грузится или API недоступно — `fallback`, чтобы вызывающий не блокировался.
 */
export function useShopSetting<T extends SettingValue>(key: string, fallback: T): T {
  const { data } = useQuery({
    queryKey: settingsKeys.all(),
    queryFn: settingsApi.list,
    staleTime: QUERY_PRESETS.static.staleTime,
  });
  const item = data?.items.find((i) => i.key === key);
  return item && typeof item.value === typeof fallback ? (item.value as T) : fallback;
}

/**
 * Поля настроек для поиска Ctrl+K: тот же кэш, что у экрана настроек, без запроса, пока ищут меньше `enabled`
 * символов, и без перезапроса на каждый символ (свежесть — как у `useShopSetting`).
 */
export function useSettingsSearchItems(enabled: boolean) {
  const { data } = useQuery({
    queryKey: settingsKeys.all(),
    queryFn: settingsApi.list,
    staleTime: QUERY_PRESETS.static.staleTime,
    enabled,
  });
  return data?.items;
}

export function useSystemQuery() {
  return useQuery({ queryKey: settingsKeys.system(), queryFn: settingsApi.system });
}

export function useMailQuery() {
  return useQuery({ queryKey: settingsKeys.mail(), queryFn: settingsApi.mail });
}

/** Пароль уходит на сервер и нигде в браузере не остаётся: форма очищается в `onDone`. */
export function useMailConnect(onDone: () => void) {
  const qc = useQueryClient();
  return useApiMutation({
    mutationFn: (body: { address: string; password: string }) => settingsApi.mailConnect(body),
    success: "Почта подключена",
    errorFallback: "Не удалось подключить почту",
    onSuccess: (fresh) => {
      qc.setQueryData(settingsKeys.mail(), fresh);
      onDone();
    },
  });
}

export function useMailDisconnect() {
  const qc = useQueryClient();
  return useApiMutation({
    mutationFn: () => settingsApi.mailDisconnect(),
    success: "Почта отключена",
    errorFallback: "Не удалось отключить почту",
    onSuccess: (fresh) => {
      qc.setQueryData(settingsKeys.mail(), fresh);
    },
  });
}

export function useRelayConnect(relay: Relay, title: string, onDone: () => void) {
  const qc = useQueryClient();
  return useApiMutation({
    mutationFn: (body: { address: string; key: string }) => settingsApi.relayConnect(relay, body),
    success: `${title} подключён, проверочное письмо отправлено на почту магазина`,
    errorFallback: `Не удалось подключить ${title}`,
    onSuccess: (fresh) => {
      qc.setQueryData(settingsKeys.mail(), fresh);
      onDone();
    },
  });
}

export function useRelayDisconnect(relay: Relay, title: string) {
  const qc = useQueryClient();
  return useApiMutation({
    mutationFn: () => settingsApi.relayDisconnect(relay),
    success: `${title} отключён`,
    errorFallback: `Не удалось отключить ${title}`,
    onSuccess: (fresh) => {
      qc.setQueryData(settingsKeys.mail(), fresh);
    },
  });
}

/** Ответ 200 с ok:false — письмо не приняли; причину показываем как есть. */
export function useMailTest() {
  return useApiMutation({
    mutationFn: (body: { to?: string; via?: Relay }) => settingsApi.mailTest(body),
    invalidate: [settingsKeys.mail()],
    errorFallback: "Не удалось отправить тестовое письмо",
    onSuccess: (r, { to }) => {
      if (r.ok) toast.success(`Тестовое письмо отправлено на ${to ?? "ящик магазина"}`);
      else toast.error(`Почта не приняла письмо: ${r.error ?? "неизвестная ошибка"}`);
    },
  });
}

/** Сохранение изменённых настроек одним запросом; ответ сервера заменяет кэш. */
export function useSaveSettings() {
  const qc = useQueryClient();
  return useApiMutation({
    mutationFn: (values: Record<string, SettingValue | null>) => settingsApi.save(values),
    // Пороги «Внимания» могли измениться.
    invalidate: [settingsKeys.inbox(), settingsKeys.system()],
    success: (_r, values) => {
      const n = Object.keys(values).length;
      return n === 1 ? "Настройка сохранена" : `Сохранено настроек: ${n}`;
    },
    errorFallback: "Не удалось сохранить",
    onSuccess: (fresh) => {
      qc.setQueryData(settingsKeys.all(), fresh);
    },
  });
}
