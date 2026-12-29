import type { SupplyGroup } from "./model/types";

const SUPPLIES = ["supplies"] as const;

/** Ключи кэша нового раздела «Поставки». */
export const supplyKeys = {
  root: () => SUPPLIES,
  lists: () => [...SUPPLIES, "list"] as const,
  list: (filter: { q: string; group: SupplyGroup; supplier: number | null }) => [...SUPPLIES, "list", filter] as const,
  one: (id: string) => [...SUPPLIES, "one", id] as const,
  history: (id: string) => [...SUPPLIES, "history", id] as const,
  comparison: (id: string, documentId: string) => [...SUPPLIES, "comparison", id, documentId] as const,
  candidates: (id: string, lineId: string, q: string) => [...SUPPLIES, "candidates", id, lineId, q] as const,
  picture: (id: string, documentId: string, fileId: string, size: number) => [...SUPPLIES, "picture", id, documentId, fileId, size] as const,
  waiting: (fileId: number) => [...SUPPLIES, "waiting", fileId] as const,
  rate: (currency: string, date: string | null) => [...SUPPLIES, "rate", currency, date] as const,
  suppliers: () => [...SUPPLIES, "suppliers"] as const,
};
