"use client";

import { createStorage } from "@shop/core/storage";
import { useCallback, useState } from "react";

const store = createStorage("session", "admin-inbox-");
const KEY = "expanded-groups";

/** Groups opened with «Показать все N» — remembered for the tab session, so a refresh does not fold them back. */
export function useExpandedGroups(): { isExpanded: (id: string) => boolean; toggle: (id: string) => void } {
  // Экран монтируется после гидрации (AuthGate): читаем хранилище сразу.
  const [ids, setIds] = useState<string[]>(() => {
    const saved = store.getJson<string[]>(KEY);
    return Array.isArray(saved) ? saved.filter((x) => typeof x === "string") : [];
  });

  const toggle = useCallback((id: string) => {
    setIds((prev) => {
      const next = prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id];
      store.setJson(KEY, next);
      return next;
    });
  }, []);

  return { isExpanded: (id) => ids.includes(id), toggle };
}
