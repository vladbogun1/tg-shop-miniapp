/** Orders placed without signing in: only the checkout and the guest's order page need it, so not in lib/api. */
import type { CreateOrderResult, GuestContact, GuestOffer } from "@shop/core/types";
import type { CreateOrderRequest } from "@shop/customer/checkout/api";
import { createOrderApi, noAuthRetry, type OrderApi } from "@shop/customer/order/api";
import { authed, http } from "./api";

const GUEST_ORDERS = "/api/guest/orders";

/**
 * Ordering without signing in. The right to an order is an HttpOnly cookie of that one order, set by `place` and
 * `enter`; there is no session to refresh, so a 403 (GUEST_SESSION_REQUIRED) goes straight to the screen.
 */
export const guestApi = {
  /** Whether the shop takes such orders now, and their limits. */
  offer: () => http.get<GuestOffer>("/api/public/guest-checkout"),
  place: (body: { email: string; locale: string; order: CreateOrderRequest }, idempotencyKey: string) =>
    http.post<CreateOrderResult>(GUEST_ORDERS, body, { "Idempotency-Key": idempotencyKey }),
  /** The link of a letter opened in another browser: its token plus the last digits of the phone. */
  enter: (id: string, token: string, phoneEnd: string) => http.post<void>(`${GUEST_ORDERS}/${id}/session`, { token, phoneEnd }),
  contact: (id: string) => http.get<GuestContact>(`${GUEST_ORDERS}/${id}/contact`),
  correctEmail: (id: string, email: string) => http.put<GuestContact>(`${GUEST_ORDERS}/${id}/email`, { email }),
  sendLetter: (id: string) => http.post<GuestContact>(`${GUEST_ORDERS}/${id}/letter`),
  /** Moves the order to the signed-in account; only in the browser it was placed in (otherwise GUEST_CODE_REQUIRED). */
  addToAccount: (id: string) => authed(() => http.post<void>(`${GUEST_ORDERS}/${id}/claim`)),
  /** The order screen's calls for this one order (the upload address carries its id). */
  order: (id: string): OrderApi =>
    createOrderApi(http, noAuthRetry, { returnTo: "SITE", paths: { orders: GUEST_ORDERS, uploads: `${GUEST_ORDERS}/${id}/uploads` } }),
};
