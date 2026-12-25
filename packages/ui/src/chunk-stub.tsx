"use client";

/**
 * Замена ленивому компоненту, чей чанк не загрузился (`dynamic(() => withChunkStub(import(...)))`).
 *
 * Без `.catch` отказ уходит в ближайший Error Boundary, и тот заменяет всю страницу, вместе с формой заказа.
 * Здесь страница остаётся на месте: чанк-ошибка передаётся скрипту восстановления (перезагрузка в его пределах
 * или плашка), а на месте компонента встаёт заглушка с кнопкой «Оновити». Чужие ошибки (баг в коде) пробрасываются.
 */
import { recoverFromChunkError, isChunkError } from "@shop/core/chunk-recovery";
import { useEffect, useSyncExternalStore, type ReactNode } from "react";

const TEXT = {
  uk: ["Не вдалося завантажити частину сторінки.", "Оновити"],
  ru: ["Не удалось загрузить часть страницы.", "Обновить"],
  en: ["Part of the page failed to load.", "Refresh"],
} as const;

// How many stubs are on screen: the checkout buttons read it and stay disabled (a step that did not load cannot be passed).
let shown = 0;
const listeners = new Set<() => void>();
export function registerStub(): () => void {
  shown++;
  listeners.forEach((l) => l());
  let done = false;
  return () => {
    if (done) return;
    done = true;
    shown--;
    listeners.forEach((l) => l());
  };
}
const subscribe = (l: () => void) => {
  listeners.add(l);
  return () => void listeners.delete(l);
};
/** Is a chunk stub on screen right now? */
export function useChunkStubShown(): boolean {
  return useSyncExternalStore(subscribe, () => shown > 0, () => false);
}

export function ChunkStub() {
  useEffect(() => registerStub(), []);
  const lang = typeof document === "undefined" ? "uk" : document.documentElement.lang.slice(0, 2);
  const [text, label] = TEXT[lang === "ru" || lang === "en" ? lang : "uk"];
  return (
    <div role="alert" className="flex items-center justify-between gap-3 rounded-[var(--r-card,12px)] border border-[var(--line,#333)] p-3 text-[14px]">
      <span>{text}</span>
      <button type="button" className="flex-none rounded-lg bg-[#FF6600] px-3 py-2 font-bold text-[#0E0E10]" onClick={() => location.reload()}>
        {label}
      </button>
    </div>
  );
}

/**
 * Ленивый импорт компонента с заглушкой: `dynamic(() => withChunkStub(import("./X").then((m) => m.X)))`.
 * Не-chunk ошибка летит дальше (её поймает Error Boundary), chunk-ошибка → сигнал скрипту восстановления и заглушка.
 * `Fallback` — своя заглушка (для декоративного: `() => null`).
 */
export function withChunkStub<C>(load: Promise<C>, Fallback?: () => ReactNode): Promise<C> {
  return load.catch((error: unknown) => {
    if (!isChunkError(error)) throw error;
    recoverFromChunkError(error);
    return (Fallback ?? ChunkStub) as unknown as C;
  });
}

/** То же для `React.lazy`, которому нужен модуль `{ default }`. */
export function lazyChunkStub<C>(load: Promise<{ default: C }>): Promise<{ default: C }> {
  return withChunkStub(load.then((m) => m.default), undefined).then((c) => ({ default: c }));
}
