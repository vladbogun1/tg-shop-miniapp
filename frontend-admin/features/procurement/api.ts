/**
 * API очереди предзаказа (/api/admin/preorders/*) и себестоимости (/api/admin/costing/*). Закупочная цена
 * приходит только главному админу и админам с правом «Финансы»; без права эндпоинты отвечают 403.
 */
import { apiDelete, apiGet, apiPost } from "@/lib/http";
import { apiOrigin } from "@/lib/origin";
import { getAccessToken } from "@/lib/session";
import type { Demand, OrderProfit, ProductCost, Reconcile, ReleaseResult, Subscriber } from "./model/types";

const PRE = "/api/admin/preorders";
const COST = "/api/admin/costing";

export const preordersApi = {
  productSubscribers: (productId: string) => apiGet<Subscriber[]>(`${PRE}/subscribers?productId=${encodeURIComponent(productId)}`),
  removeSubscriber: (id: number) => apiDelete<void>(`${PRE}/subscriptions/${id}`),
  demand: () => apiGet<Demand[]>(`${PRE}/demand`),
  /** Раздать брони, когда остаток вырос не от поставки. */
  release: (productId: string, variantId: string | null) => apiPost<ReleaseResult>(`${PRE}/demand/release`, { productId, variantId }),
};

export const costingApi = {
  access: () => apiGet<{ finance: boolean }>(`${COST}/access`),
  product: (productId: string) => apiGet<ProductCost>(`${COST}/products/${encodeURIComponent(productId)}`),
  reconcile: () => apiPost<Reconcile>(`${COST}/reconcile`),
  order: (orderId: string) => apiGet<OrderProfit>(`${COST}/orders/${orderId}`),
};

/** Скачать файл с токеном (ссылкой нельзя: нужен заголовок Authorization). */
export function fetchWithToken(path: string): Promise<Response> {
  return fetch(`${apiOrigin}${path}`, { headers: { Authorization: `Bearer ${getAccessToken() ?? ""}` }, credentials: "include" });
}

export const PREORDERS_PATH = PRE;
