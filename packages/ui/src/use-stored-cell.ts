"use client";

import { useSyncExternalStore } from "react";
import type { StorageCell } from "@shop/core/storage-cell";

/**
 * Сырая строка из ячейки хранилища (`storageCell`). Сервер и проход гидрации видят `fallback` (по умолчанию `null`),
 * затем значение из хранилища — как раньше после `useEffect`, но без `setState` в эффекте и без #418.
 * Снимок — строка, разбирайте её в `useMemo`; пишите через `cell.write`, чтобы подписчики узнали об изменении.
 */
export function useStoredCell(cell: StorageCell, fallback: string | null = null): string | null {
  return useSyncExternalStore(cell.subscribe, cell.read, () => fallback);
}
