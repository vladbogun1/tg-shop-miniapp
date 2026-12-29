/** Перенос заказов, оформленных без входа, в аккаунт: код на почту из заказа → список → добавить. */
import type { HttpClient } from "@shop/core/http";
import type { GuestOrderAdded, GuestOrderToAdd } from "@shop/core/types";

export interface GuestClaimApi {
  /** Ответ одинаковый, есть заказ с такой почтой или нет. */
  sendCode(email: string): Promise<void>;
  open(code: string): Promise<GuestOrderToAdd[]>;
  /** `problem` — почему заказ не добавлен (текст для покупателя), null — добавлен. */
  add(orderIds: string[]): Promise<GuestOrderAdded[]>;
}

const BASE = "/api/me/guest-orders";

export function createGuestClaimApi(http: Pick<HttpClient, "post">, authed: <T>(call: () => Promise<T>) => Promise<T>): GuestClaimApi {
  return {
    sendCode: (email) => authed(() => http.post<void>(`${BASE}/code`, { email })),
    open: (code) => authed(() => http.post<GuestOrderToAdd[]>(`${BASE}/open`, { code })),
    add: (orderIds) => authed(() => http.post<GuestOrderAdded[]>(`${BASE}/add`, { orderIds })),
  };
}
