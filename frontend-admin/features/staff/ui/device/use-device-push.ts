"use client";

import { useApiMutation } from "@shop/ui/mutation";
import { toast } from "@shop/ui/toast";
import { useCallback, useEffect, useState } from "react";
import { useHydrated } from "@shop/ui/use-hydrated";
import { isIosBelow } from "@/lib/ios-version";
import { iosVersion, isIos, swEnabled, usePwa } from "@/lib/pwa";
import {
  currentSubscription,
  disablePush,
  enablePush,
  notificationKeys,
  pushApi,
  pushPermission,
  pushSupported,
  usePushConfig,
  type PushPermission,
} from "@/features/notification";

/** Состояние push на ЭТОМ устройстве + включение/выключение и тест. */
export function useDevicePush() {
  const pwa = usePwa();
  const configQ = usePushConfig();
  const config = configQ.data;
  const mounted = useHydrated();
  const [permission, setPermission] = useState<PushPermission>(pushPermission);
  const [subscribed, setSubscribed] = useState<boolean | null>(null);
  const [endpoint, setEndpoint] = useState<string | null>(null);

  const refreshLocal = useCallback(async () => {
    const permissionNow = pushPermission();
    const sub = await currentSubscription();
    setPermission(permissionNow);
    setSubscribed(!!sub);
    setEndpoint(sub?.endpoint ?? null);
  }, []);

  // Первое чтение подписки устройства: ответ приходит обещанием, состояние ставится в его обработчике.
  useEffect(() => {
    let alive = true;
    void currentSubscription().then((sub) => {
      if (!alive) return;
      setSubscribed(!!sub);
      setEndpoint(sub?.endpoint ?? null);
    });
    return () => {
      alive = false;
    };
  }, []);

  const toggleM = useApiMutation({
    mutationFn: async (on: boolean) => {
      if (on) await enablePush(config?.publicKey ?? "");
      else await disablePush();
      return on;
    },
    success: (on) => (on ? "Уведомления включены на этом устройстве" : "Уведомления на этом устройстве выключены"),
    toastOnError: false,
    onError: (e) => toast.error(e instanceof Error ? e.message : "Не удалось изменить уведомления"),
    invalidate: [notificationKeys.pushConfig()],
  });
  const testM = useApiMutation({
    mutationFn: () => pushApi.test(endpoint),
    errorFallback: "Не удалось отправить тест",
    onSuccess: async (r) => {
      if (r.sent > 0) toast.success("Тест отправлен — уведомление придёт через пару секунд");
      else if (r.removed > 0) {
        toast.error("Подписка устарела — включите уведомления заново");
        await refreshLocal();
      } else toast.error("Push-сервис не принял уведомление — попробуйте позже");
    },
  });

  const ios = isIos();
  const iosV = iosVersion();
  // iPhone: Push API есть только внутри установленного (с экрана «Домой») приложения.
  const iosNeedsInstall = ios && !pwa.standalone;
  const serverOn = !!config?.enabled && !!config.publicKey;
  const supported = pushSupported() && swEnabled;

  return {
    mounted,
    configLoading: configQ.isLoading,
    devices: config?.devices ?? 0,
    permission,
    subscribed,
    ios,
    iosTooOld: ios && iosV !== null && isIosBelow(iosV, 16, 4),
    iosNeedsInstall,
    serverOn,
    canToggle: supported && serverOn && !iosNeedsInstall && permission !== "denied",
    busy: toggleM.isPending ? ("toggle" as const) : testM.isPending ? ("test" as const) : null,
    toggle(on: boolean) {
      if (!config?.publicKey) return;
      toggleM.mutate(on, { onSettled: () => void refreshLocal() });
    },
    test: () => testM.mutate(),
  };
}

export type DevicePush = ReturnType<typeof useDevicePush>;
