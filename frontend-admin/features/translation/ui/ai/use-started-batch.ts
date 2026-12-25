"use client";

import { createStorage } from "@shop/core/storage";
import { useCallback, useState } from "react";

const store = createStorage("session", "admin-translations-");
const KEY = "ai-batch";

/** Номер пакета «Перевести с ИИ», итог которого показан на экране: переживает обновление вкладки, пока она открыта. */
export interface StartedBatch {
  batchId: number | null;
  remember: (id: number) => void;
  forget: () => void;
}

export function useStartedBatch(): StartedBatch {
  // Экран монтируется после гидрации (AuthGate), так что хранилище читаем при создании состояния.
  const [batchId, setBatchId] = useState<number | null>(() => {
    const saved = store.getJson<number>(KEY);
    return typeof saved === "number" && Number.isInteger(saved) && saved > 0 ? saved : null;
  });

  const remember = useCallback((id: number) => {
    store.setJson(KEY, id);
    setBatchId(id);
  }, []);
  const forget = useCallback(() => {
    store.removeItem(KEY);
    setBatchId(null);
  }, []);
  return { batchId, remember, forget };
}
