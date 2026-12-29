"use client";

/**
 * Адрес картинки, полученной с токеном. Один на картинку, сколько бы раз она ни была на экране: из одного длинного
 * скрина вырезаны все строки заказа, и свой адрес у каждой заставил бы браузер распаковать его столько же раз —
 * телефону на это не хватит памяти. Адрес живёт, пока его кто-то показывает.
 */
import { useCallback, useSyncExternalStore } from "react";

const shared = new WeakMap<Blob, { url: string; used: number }>();

function hold(blob: Blob): () => void {
  const entry = shared.get(blob) ?? { url: URL.createObjectURL(blob), used: 0 };
  entry.used++;
  shared.set(blob, entry);
  return () => {
    if (--entry.used > 0) return;
    URL.revokeObjectURL(entry.url);
    shared.delete(blob);
  };
}

const nothing = () => undefined;

export function useObjectUrl(blob: Blob | undefined): string | null {
  // React сам сверяет значение сразу после подписки, поэтому новый адрес не нужно объявлять.
  const subscribe = useCallback(() => (blob ? hold(blob) : nothing), [blob]);
  return useSyncExternalStore(
    subscribe,
    () => (blob ? (shared.get(blob)?.url ?? null) : null),
    () => null,
  );
}
