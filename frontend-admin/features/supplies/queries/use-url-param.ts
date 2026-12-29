"use client";

import { useSearchParams } from "next/navigation";
import { useCallback } from "react";

/** Значение из адреса: ссылка и «Назад» возвращают туда же. Пустое адрес не засоряет. */
export function useUrlValue(name: string): [string, (value: string) => void] {
  const value = useSearchParams().get(name) ?? "";
  const set = useCallback(
    (next: string) => {
      const params = new URLSearchParams(window.location.search);
      if (next === "") params.delete(name);
      else params.set(name, next);
      const query = params.toString();
      // Именно null: со своим состоянием истории Next не заметит смены адреса и useSearchParams не обновится.
      window.history.replaceState(null, "", window.location.pathname + (query ? `?${query}` : ""));
    },
    [name],
  );
  return [value, set];
}

/** То же для вкладок: первая из списка — вид по умолчанию, в адрес не пишется; чужое значение — тоже она. */
export function useUrlChoice<T extends string>(name: string, allowed: readonly T[]): [T, (value: T) => void] {
  const [got, write] = useUrlValue(name);
  const set = useCallback((next: T) => write(next === allowed[0] ? "" : next), [write, allowed]);
  return [allowed.find((x) => x === got) ?? allowed[0], set];
}
