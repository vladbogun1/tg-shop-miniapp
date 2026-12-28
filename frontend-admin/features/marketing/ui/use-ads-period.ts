"use client";

import { localStore } from "@shop/core/storage";
import { storageCell } from "@shop/core/storage-cell";
import { useStoredCell } from "@shop/ui/use-stored-cell";
import { useCallback, useMemo } from "react";
import { parsePeriod, type AdPeriod } from "../model/period";

const cell = storageCell(localStore, "tgshop_admin_ads_period");

/** Период раздела «Реклама»: общий у списка и страницы ссылки, запоминается в браузере. */
export function useAdsPeriod(): [AdPeriod, (p: AdPeriod) => void] {
  const raw = useStoredCell(cell);
  const value = useMemo(() => parsePeriod(raw), [raw]);
  return [value, useCallback((p: AdPeriod) => cell.write(JSON.stringify(p)), [])];
}
