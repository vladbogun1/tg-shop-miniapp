import type { Correcting } from "./model/correction";
import type { SupplyResolution } from "./model/issue";
import type { ShelfAction, SupplyCostCommand, SupplyGroup, SupplyOldPrice, SupplyPreorderTerms } from "./model/types";

const SUPPLIES = ["supplies"] as const;

/** Ключи кэша нового раздела «Поставки». */
export const supplyKeys = {
  root: () => SUPPLIES,
  /** Поставка, в которую ведёт адрес прежнего экрана. */
  former: (kind: "draftId" | "batchId", id: string) => [...SUPPLIES, "former", kind, id] as const,
  lists: () => [...SUPPLIES, "list"] as const,
  list: (filter: { q: string; group: SupplyGroup; supplier: number | null }) => [...SUPPLIES, "list", filter] as const,
  one: (id: string) => [...SUPPLIES, "one", id] as const,
  /** Всё про коробку лежит под ключом поставки: изменилась она — перечитывается и коробка. */
  sheet: (id: string, box: string) => [...SUPPLIES, "one", id, "sheet", box] as const,
  receipt: (id: string, box: string, finished: boolean) => [...SUPPLIES, "one", id, "receipt", box, finished] as const,
  boxResult: (id: string, box: string) => [...SUPPLIES, "one", id, "result", box] as const,
  resolution: (id: string, resolution: SupplyResolution) => [...SUPPLIES, "one", id, "resolution", resolution] as const,
  /** Деньги, продажи и показ на сайте меняются вместе с поставкой и лежат под её ключом. */
  costs: (id: string) => [...SUPPLIES, "one", id, "costs"] as const,
  costPreview: (id: string, command: SupplyCostCommand | null) => [...SUPPLIES, "one", id, "cost-preview", command] as const,
  correction: (id: string, asked: Correcting) => [...SUPPLIES, "one", id, "correction", asked] as const,
  cancelPreview: (id: string, lineIds: readonly string[]) => [...SUPPLIES, "one", id, "cancel-preview", lineIds] as const,
  preorderPreview: (id: string, terms: SupplyPreorderTerms) => [...SUPPLIES, "one", id, "preorder-preview", terms] as const,
  queue: (id: string) => [...SUPPLIES, "one", id, "queue"] as const,
  sales: (id: string) => [...SUPPLIES, "one", id, "sales"] as const,
  shelf: (id: string) => [...SUPPLIES, "one", id, "shelf"] as const,
  shelfPreview: (id: string, productId: string, action: ShelfAction | null) => [...SUPPLIES, "one", id, "shelf-preview", productId, action] as const,
  history: (id: string) => [...SUPPLIES, "history", id] as const,
  comparison: (id: string, documentId: string) => [...SUPPLIES, "comparison", id, documentId] as const,
  candidates: (id: string, lineId: string, q: string) => [...SUPPLIES, "candidates", id, lineId, q] as const,
  picture: (id: string, documentId: string, fileId: string, size: number) => [...SUPPLIES, "picture", id, documentId, fileId, size] as const,
  waiting: (fileId: number) => [...SUPPLIES, "waiting", fileId] as const,
  rate: (currency: string, date: string | null) => [...SUPPLIES, "rate", currency, date] as const,
  oldStock: () => [...SUPPLIES, "old-stock"] as const,
  oldPrices: (prices: readonly SupplyOldPrice[]) => [...SUPPLIES, "old-prices", prices] as const,
  suppliers: () => [...SUPPLIES, "suppliers"] as const,
  supplierBook: (archived: boolean) => [...SUPPLIES, "suppliers", "book", archived] as const,
};
