/** Перенос заказов, оформленных без входа, в аккаунт: код на почту из заказа → список → добавить. */
import type { GuestOrderAdded, GuestOrderToAdd } from "@shop/core/types";

export interface GuestClaimApi {
  /** Ответ одинаковый, есть заказ с такой почтой или нет. */
  sendCode(email: string): Promise<void>;
  open(code: string): Promise<GuestOrderToAdd[]>;
  /** `problem` — почему заказ не добавлен (текст для покупателя), null — добавлен. */
  add(orderIds: string[]): Promise<GuestOrderAdded[]>;
}

const BASE = "/api/me/guest-orders";

/** `post` — запрос вошедшего покупателя, как его делает приложение. */
export function createGuestClaimApi(post: <T>(path: string, body: unknown) => Promise<T>): GuestClaimApi {
  return {
    sendCode: (email) => post<void>(`${BASE}/code`, { email }),
    open: (code) => post<GuestOrderToAdd[]>(`${BASE}/open`, { code }),
    add: (orderIds) => post<GuestOrderAdded[]>(`${BASE}/add`, { orderIds }),
  };
}
