"use client";

import { localStore } from "@shop/core/storage";
import { useState } from "react";
import { DEFAULT_PERIOD, isValidPeriod, PERIOD_STORAGE_KEY, type OrdersPeriod } from "../model/period";

function readPeriod(): OrdersPeriod {
  try {
    const raw = localStore.getItem(PERIOD_STORAGE_KEY);
    const parsed = raw ? JSON.parse(raw) : null;
    if (isValidPeriod(parsed)) return parsed;
  } catch {
    /* private mode / bad JSON: keep the default */
  }
  return DEFAULT_PERIOD;
}

/** Stateful period, persisted to localStorage. SSR-safe (starts at the default). */
export function useOrdersPeriod(): [OrdersPeriod, (p: OrdersPeriod) => void] {
  // Экран монтируется после гидрации (AuthGate): сохранённый период читаем сразу.
  const [value, setValue] = useState<OrdersPeriod>(readPeriod);

  function update(p: OrdersPeriod) {
    setValue(p);
    try {
      localStore.setItem(PERIOD_STORAGE_KEY, JSON.stringify(p));
    } catch {
      /* not worth surfacing */
    }
  }

  return [value, update];
}
