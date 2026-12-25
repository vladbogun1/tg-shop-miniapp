"use client";

/**
 * The metrics page's own period + channel, remembered per browser. It used to share
 * `tgshop_admin_range` with the orders board, so picking "Год" here changed the kanban filter.
 */
import { localStore } from "@shop/core/storage";
import { useCallback, useMemo } from "react";
import { storageCell } from "@shop/core/storage-cell";
import { useStoredCell } from "@shop/ui/use-stored-cell";
import { DEFAULT_PERIOD, isValid } from "../model/period";
import type { PeriodParams } from "../model/types";

const KEY = "tgshop_admin_metrics_period";
const periodCell = storageCell(localStore, KEY);

function parsePeriod(raw: string | null): PeriodParams {
  try {
    const parsed = raw ? JSON.parse(raw) : null;
    if (isValid(parsed)) return parsed;
  } catch {
    /* bad JSON: keep the default */
  }
  return DEFAULT_PERIOD;
}

export function useMetricsPeriod(): [PeriodParams, (p: PeriodParams) => void] {
  // Сервер и гидрация — период по умолчанию, затем сохранённый (ячейка без setState в эффекте).
  const raw = useStoredCell(periodCell);
  const value = useMemo(() => parsePeriod(raw), [raw]);
  const update = useCallback((p: PeriodParams) => periodCell.write(JSON.stringify(p)), []);

  return [value, update];
}
