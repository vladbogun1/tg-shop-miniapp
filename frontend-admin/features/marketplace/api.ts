import type { Schemas } from "@shop/core/api/schemas";
import { apiDelete, apiGet, apiPost, apiPut } from "@/lib/http";

export type RozetkaAccount = Schemas["AccountView"];
export type RozetkaMode = RozetkaAccount["mode"];
export type ListingRow = Schemas["ListingRow"];
export type RozetkaItemPage = Schemas["RozetkaItemPage"];
export type RozetkaItemRow = Schemas["RozetkaItemRow"];
export type ShadowOrderRow = Schemas["ShadowOrderRow"];
export type LinkRequest = Schemas["RozetkaLinkRequest"];

const BASE = "/api/admin/marketplace/rozetka";

export const marketplaceApi = {
  account: () => apiGet<RozetkaAccount>(BASE),
  /** Пароль уходит только сюда и обратно не возвращается. */
  connect: (username: string, password: string) => apiPut<RozetkaAccount>(`${BASE}/credentials`, { username, password }),
  check: () => apiPost<RozetkaAccount>(`${BASE}/check`, {}),
  settings: (body: { mode?: RozetkaMode; commissionBp?: number }) => apiPut<RozetkaAccount>(`${BASE}/settings`, body),
  disconnect: () => apiDelete<RozetkaAccount>(`${BASE}/credentials`),
  items: (page: number) => apiGet<RozetkaItemPage>(`${BASE}/items?page=${page}`),
  listings: () => apiGet<ListingRow[]>(`${BASE}/listings`),
  link: (body: LinkRequest) => apiPost<{ id: number }>(`${BASE}/listings`, body),
  pause: (id: number, paused: boolean) => apiPut<void>(`${BASE}/listings/${id}/pause`, { paused }),
  extraMarkup: (id: number, extraMarkupBp: number) => apiPut<void>(`${BASE}/listings/${id}/extra-markup`, { extraMarkupBp }),
  unlink: (id: number) => apiDelete<void>(`${BASE}/listings/${id}`),
  orders: (state: string | null) => apiGet<ShadowOrderRow[]>(`${BASE}/orders?limit=100${state ? `&state=${state}` : ""}`),
};
