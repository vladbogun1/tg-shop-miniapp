/**
 * Browser API client for the website.
 *
 * Everything goes to the SAME origin (`/api/...`): in production the gateway routes it to the
 * backend, in development `next.config.ts` rewrites it. Authentication is the backend's HttpOnly
 * `access` cookie — this file never sees a token. When a `/api/me/**` call comes back 401/403 the
 * client tries `POST /api/auth/web/refresh` ONCE (the refresh cookie is scoped to /api/auth/web, so
 * only that call carries it) and repeats the request; a second failure means "guest".
 */
import { ApiError } from "@shop/core/errors";
import { createHttpClient, newIdempotencyKey, type RequestFailure } from "@shop/core/http";
import { type AuthUser, type CreateOrderResult, type Message, type NpCity, type NpWarehouse, type OrderDetail, type OrderLimits, type OrderSummary, type PaymentOption, type PaymentStart, type Product, type PromoPreview, type SendMessageRequest } from "@shop/core/types";
import { type CatalogSchema } from "@shop/core/catalog";
import { type CartLineInput, type ServerCart } from "@shop/core/cart";
import { createAdsApi } from "@shop/customer/ads/api";
import { createCartApi } from "@shop/customer/cart/api";
import { type CreateOrderRequest, createCheckoutApi } from "@shop/customer/checkout/api";
import { type GuestContact, type GuestOffer } from "@shop/core/types";
import { createGiftApi } from "@shop/customer/gift/api";
import { createReviewApi } from "@shop/customer/review/api";
import { createOrderApi, noAuthRetry, type OrderApi } from "@shop/customer/order/api";
import { getActiveLocale, getActiveTag } from "@shop/core/i18n";
import { type PublicCategory, type PublicProductPage, type StorefrontProduct, type WebLoginStart, type WebLoginStatus, type WebSession } from "@shop/core/site";
import { makeT } from "@/i18n";

export { ApiError, newIdempotencyKey };

const http = createHttpClient({
  baseUrl: "",
  getToken: () => null,
  credentials: "include",
  getLocale: getActiveTag,
  messages: {
    offline: () => makeT(getActiveLocale())("common.offline"),
    unauthorized: () => makeT(getActiveLocale())("common.sessionExpired"),
    http: (status) => makeT(getActiveLocale())("common.httpError", { status }),
  },
  onFailure: (failure) => failureListener?.(failure),
});

/**
 * Who hears about failed requests — the visitor journal (lib/analytics, a client module), which
 * registers itself; importing it here would drag client code into everything that uses the API.
 */
let failureListener: ((failure: RequestFailure) => void) | null = null;

export function onApiFailure(listener: (failure: RequestFailure) => void): void {
  failureListener = listener;
}

// ---- refresh-once ----------------------------------------------------------

let refreshing: Promise<boolean> | null = null;

/** One refresh at a time: parallel 401s share the same attempt (refresh tokens rotate). */
export function refreshSession(): Promise<boolean> {
  if (!refreshing) {
    refreshing = http
      .post<void>("/api/auth/web/refresh")
      .then(() => true)
      .catch(() => false)
      .finally(() => {
        // Let the next expiry (15 min later) trigger a fresh attempt.
        setTimeout(() => {
          refreshing = null;
        }, 0);
      });
  }
  return refreshing;
}

export function isAuthFailure(e: unknown): boolean {
  return e instanceof ApiError && (e.status === 401 || e.status === 403);
}

/** A signed-in customer's POST for the rare forms that load on demand and keep their own api with them. */
export const authedPost = <T>(path: string, body: unknown): Promise<T> => authed(() => http.post<T>(path, body));

/** Runs an authenticated call; on 401/403 refreshes the session once and retries. */
async function authed<T>(call: () => Promise<T>): Promise<T> {
  try {
    return await call();
  } catch (e) {
    if (!isAuthFailure(e)) throw e;
    // Even a failed refresh is followed by one retry: another tab may have rotated the refresh
    // token a moment ago (the backend answers 401 to the stale one but keeps the session alive).
    await refreshSession();
    return call();
  }
}

/**
 * Last-chance cart write while the page is being hidden or closed: `keepalive` lets the request
 * outlive the page, which a normal fetch (and the debounce timer in front of it) would not. No
 * refresh-and-retry here — there is no page left to retry from.
 */
export function putCartOnUnload(lines: CartLineInput[]): void {
  http.putOnUnload("/api/me/cart", { lines });
}

// ---- payloads ----------------------------------------------------------------

export interface CatalogQuery {
  category?: string;
  q?: string;
  inStock?: boolean;
  priceMax?: number;
  sort?: string;
  page?: number;
  size?: number;
}

export function catalogSearchParams(q: CatalogQuery): URLSearchParams {
  const sp = new URLSearchParams();
  if (q.category) sp.set("category", q.category);
  if (q.q) sp.set("q", q.q);
  if (q.inStock) sp.set("inStock", "true");
  if (q.priceMax) sp.set("priceMax", String(q.priceMax));
  if (q.sort && q.sort !== "default") sp.set("sort", q.sort);
  sp.set("page", String(q.page ?? 0));
  sp.set("size", String(q.size ?? 24));
  return sp;
}

// ---- endpoints -------------------------------------------------------------------

/** Заказы, оплата, чеки, чат заказа (@shop/customer/order); закрытые вызовы — с «обнови сессию и повтори». */
export const orderApi = createOrderApi(http, authed, { returnTo: "SITE" });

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

export const api = {
  /** Переходы с рекламы (@shop/customer/ads); доступно и гостю. */
  ads: createAdsApi(http, false),
  // public catalog
  categories: () => http.get<PublicCategory[]>("/api/public/categories"),
  products: (q: CatalogQuery) =>
    http.get<PublicProductPage>(`/api/public/products?${catalogSearchParams(q).toString()}`),
  /** Every public product, light items (specs included) — the comparison picks its own from it. */
  allCards: () => http.get<PublicProductPage>("/api/public/products?all=1&view=card"),
  catalogSchema: () => http.get<CatalogSchema>("/api/public/catalog/schema"),
  /** Mini App endpoint, unchanged — used to re-validate cart lines by id. */
  /** Товар по адресу страницы (ссылка в чате). */
  productBySlug: (slug: string) => http.get<StorefrontProduct>(`/api/public/products/by-slug/${encodeURIComponent(slug)}`),
  productById: (id: string) => http.get<StorefrontProduct | Product>(`/api/products/${id}`),
  // web login
  loginStart: () => http.post<WebLoginStart>("/api/auth/web/start"),
  loginStatus: (loginId: string) =>
    http.get<{ status: WebLoginStatus }>(
      `/api/auth/web/status?loginId=${encodeURIComponent(loginId)}`
    ),
  loginComplete: (loginId: string) =>
    http.post<{ user: AuthUser }>("/api/auth/web/complete", { loginId }),
  devLogin: (telegramUserId: number) =>
    http.post<{ user: AuthUser }>("/api/auth/web/dev-login", { telegramUserId }),
  logout: () => http.post<void>("/api/auth/web/logout"),

  // customer (cookie session)
  unreadCount: () => authed(() => http.get<{ count: number }>("/api/me/unread-count")),
  sessions: () => authed(() => http.get<WebSession[]>("/api/me/sessions")),
  revokeSession: (id: string) => authed(() => http.del<void>(`/api/me/sessions/${id}`)),
  revokeAllSessions: () => authed(() => http.del<void>("/api/me/sessions")),
  setLocale: (locale: string) =>
    authed(() => http.post<void>(`/api/me/locale?locale=${encodeURIComponent(locale)}`)),
  // server-side cart (shared with the Mini App; see lib/cart-sync.ts)
  cart: createCartApi(http, authed),
  /** Оформление: промокод, Нова пошта, лимиты, варианты оплаты, создание заказа (@shop/customer/checkout). */
  checkout: createCheckoutApi(http, authed),
  /** Подарок за сумму и кейс: публичный подарок, открытие/замена/размер (@shop/customer/gift). */
  gift: createGiftApi(http, authed),
  /** Список и заказ — для кабинета и подстановки в оформление; экран заказа ходит через lib/order-access. */
  orders: () => orderApi.list(),
  order: (id: string) => orderApi.get(id),

  /** Отзывы и бонус-коды (V44): лента, ожидающие строки, мои отзывы, отправка (@shop/customer/review). */
  reviews: createReviewApi(http, authed),
};

export type { CreateOrderItem, CreateOrderRequest, NpBboxParams } from "@shop/customer/checkout/api";
export type {
  AuthUser,
  CartLineInput,
  ServerCart,
  Message,
  NpCity,
  NpWarehouse,
  OrderDetail,
  OrderSummary,
  CreateOrderResult,
  PaymentOption,
  PaymentStart,
  PromoPreview,
  PublicCategory,
  PublicProductPage,
  SendMessageRequest,
  StorefrontProduct,
  WebLoginStatus,
  WebSession,
};
