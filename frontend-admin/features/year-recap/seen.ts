"use client";

import { localStore } from "@shop/core/storage";
import { storageCell } from "@shop/core/storage-cell";
import { useStoredCell } from "@shop/ui/use-stored-cell";
import { RECAP_YEAR } from "./queries";

const cell = storageCell(localStore, `admin:year-recap-seen:${RECAP_YEAR}`);

/** Плашку уже закрыли или открыли по ней итоги на этом устройстве; дальше вход — кнопка в «Метриках». */
export function useRecapSeen(): boolean {
  return useStoredCell(cell) === "1";
}

export function markRecapSeen() {
  cell.write("1");
}
