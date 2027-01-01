/**
 * Direct backend calls for the specs: preparing a "parallel" change (another admin, an order
 * placed meanwhile) and checking what the UI actually saved. Uses the token from global setup.
 */
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { request, type APIRequestContext } from "@playwright/test";
import { API_URL, E2E_DIR, backendEnv } from "../env.js";
import { PAYMENT_OPTION } from "./seed.js";

export const AUTH_DIR = path.join(E2E_DIR, ".auth");
export const TOKEN_FILE = path.join(AUTH_DIR, "token.json");
export const STORAGE_FILE = path.join(AUTH_DIR, "admin.json");

export function savedToken(): string {
  return (JSON.parse(fs.readFileSync(TOKEN_FILE, "utf8")) as { token: string }).token;
}

/** Minimal shapes of what the specs read back. */
export interface OrderDetail {
  id: string;
  status: string;
  trackingNumber: string | null;
  rejectReasonCode?: string | null;
  totalMinor: number;
  receivedMinor: number;
  refundedMinor?: number;
  paid: boolean;
  /** Pay online by then or the order is cancelled (PAYMENT_TIMEOUT); null = before online payment. */
  paymentDueAt?: string | null;
  amountDueMinor?: number;
  items: { id: number; title: string; quantity: number; returnedQty?: number }[];
  /** Admin-only extras (V68/V69): the parcel coming back, the two sides of an exchange. */
  admin?: {
    returnStatus?: string | null;
    exchangeOfId?: string | null;
    exchangeOrderIds?: string[];
    mergedIntoId?: string | null;
    mergedFromIds?: string[];
    /** The money journal of the order (V68). */
    movements?: { kind: string; channel: string; amountMinor: number; invoiceExtId?: string | null }[];
  } | null;
  deliveryMethod?: string;
  npWarehouseName?: string | null;
  discountMinor?: number;
}

/** One monobank invoice of an order (GET /api/admin/orders/{id}/payments). */
export interface Invoice {
  invoiceId: string;
  status: string;
  amountMinor: number;
  refundedMinor: number;
  refundPending: boolean;
  maskedPan?: string | null;
}

export interface AdminProduct {
  id: string;
  title: string;
  description: string | null;
  priceMinor: number;
  currency: string;
  stock: number;
  active: boolean;
  slug?: string;
  variants?: { id: string; name: string; stock: number }[];
  tags?: { id: string }[];
  images?: { key?: string; url?: string }[];
}

export interface InboxGroup {
  id: string;
  title: string;
  count: number;
  dismissible: boolean;
  items: {
    key: string;
    type: string;
    entityId: string;
    version: string;
    shortId?: string | null;
    subtitle?: string | null;
  }[];
}
export interface Inbox {
  total: number;
  groups: InboxGroup[];
}

export interface Board {
  columns: Record<string, { id: string; totalMinor: number }[]>;
  counts: Record<string, number>;
  sums?: Record<string, number>;
}

export class Api {
  private constructor(private readonly ctx: APIRequestContext) {}

  static async create(token = savedToken()): Promise<Api> {
    const ctx = await request.newContext({
      baseURL: API_URL,
      extraHTTPHeaders: { Authorization: `Bearer ${token}`, Accept: "application/json" },
    });
    return new Api(ctx);
  }

  async dispose(): Promise<void> {
    await this.ctx.dispose();
  }

  private async json<T>(method: "get" | "post" | "put" | "patch" | "delete", url: string, data?: unknown): Promise<T> {
    const res = await this.ctx[method](url, data === undefined ? undefined : { data });
    if (!res.ok()) {
      throw new Error(`${method.toUpperCase()} ${url} → ${res.status()}: ${await res.text()}`);
    }
    const text = await res.text();
    return (text ? JSON.parse(text) : undefined) as T;
  }

  /** Raw response, for asserting on a refusal (status + error body). */
  async raw(method: "get" | "post" | "put" | "patch" | "delete", url: string, data?: unknown, timeout?: number) {
    const res = await this.ctx[method](url, { ...(data === undefined ? {} : { data }), ...(timeout ? { timeout } : {}) });
    const text = await res.text();
    let body: Record<string, unknown> = {};
    try {
      body = text ? JSON.parse(text) : {};
    } catch {
      body = { text };
    }
    return { status: res.status(), body };
  }

  /** «Переводы» export: translatable fields with their status (missing | stale | translated | all). */
  translationExport(locale: "uk" | "en", status: string, entityType?: string) {
    const type = entityType ? `&entityType=${entityType}` : "";
    return this.json<{ entityType: string; entityId: string; field: string; source: string; status: string; productTitle?: string | null }[]>(
      "get",
      `/api/admin/translations/export?locale=${locale}&status=${status}${type}`,
    );
  }

  order(id: string) {
    return this.json<OrderDetail>("get", `/api/admin/orders/${id}`);
  }

  payments(orderId: string) {
    return this.json<Invoice[]>("get", `/api/admin/orders/${orderId}/payments`);
  }

  board(range = "month") {
    return this.json<Board>("get", `/api/admin/orders/board?range=${range}&closedLimit=20`);
  }

  changeStatus(id: string, body: Record<string, unknown>) {
    return this.json<OrderDetail>("patch", `/api/admin/orders/${id}/status`, body);
  }

  inbox() {
    return this.json<Inbox>("get", "/api/admin/inbox");
  }

  inboxRestore(type: string, entityId: string) {
    return this.json<void>("post", "/api/admin/inbox/restore", { type, entityId });
  }

  answerInChat(orderId: string, text: string) {
    return this.json<{ id: number }>("post", `/api/admin/orders/${orderId}/messages`, { text, type: "TEXT" });
  }

  messages(orderId: string) {
    return this.json<{ id: number; senderType: string; text: string | null; readAt: string | null }[]>(
      "get",
      `/api/admin/orders/${orderId}/messages`
    );
  }

  async product(id: string): Promise<AdminProduct> {
    const all = await this.json<AdminProduct[]>("get", "/api/admin/products");
    const p = all.find((x) => x.id === id);
    if (!p) throw new Error(`product ${id} not found`);
    return p;
  }

  /**
   * Stock change the way another admin's save (or an order) would make it: the full product body
   * the admin form sends, with a new stock and no expectedStock.
   */
  async setProductStock(id: string, stock: number): Promise<AdminProduct> {
    const p = await this.product(id);
    return this.json<AdminProduct>("patch", `/api/admin/products/${id}`, {
      title: p.title,
      description: p.description ?? undefined,
      priceMinor: p.priceMinor,
      currency: p.currency,
      stock,
      active: p.active,
      // A decrease by hand needs a reason since V68 (it lands in «Списания»).
      ...(stock < p.stock ? { stockReason: "SOLD_OFFLINE" } : {}),
      // A raise by hand says where the units came from («Приход на склад»): a fresh purchase at 1 ₴.
      ...(stock > p.stock
        ? { stockSource: { source: "NEW", units: stock - p.stock, purchaseMinor: 100 } }
        : {}),
    });
  }

  settings() {
    return this.json<{ items: { key: string; value: unknown; defaultValue: unknown; overridden: boolean }[] }>(
      "get",
      "/api/admin/settings"
    );
  }

  audit(params = "") {
    return this.json<{ id: number; action: string; entityType: string; entityId: string | null; details: string | null }[]>(
      "get",
      `/api/admin/audit?page=0&size=50${params}`
    );
  }
}

/**
 * Customer calls (Mini App API). The e2e backend has no bot and refuses unsigned Telegram init data,
 * so a CUSTOMER bearer token is signed here with the same test JWT secret the backend runs with
 * (HS256, subject = Telegram id, claims role / tv — see JwtService). The user row must exist (seed).
 */
export function customerToken(telegramUserId: number): string {
  const b64 = (o: unknown) => Buffer.from(JSON.stringify(o)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const head = b64({ alg: "HS256", typ: "JWT" });
  const body = b64({ sub: String(telegramUserId), role: "CUSTOMER", tv: 0, iat: now, exp: now + 3600 });
  const key = Buffer.from(backendEnv().JWT_SECRET, "base64");
  const sig = crypto.createHmac("sha256", key).update(`${head}.${body}`).digest("base64url");
  return `${head}.${body}.${sig}`;
}

export class CustomerApi {
  private constructor(private readonly ctx: APIRequestContext) {}

  /** `clientIp`: the address the backend rate-limits by (X-Forwarded-For), for a spec that places several orders. */
  static async create(telegramUserId: number, clientIp?: string): Promise<CustomerApi> {
    const ctx = await request.newContext({
      baseURL: API_URL,
      extraHTTPHeaders: {
        Authorization: `Bearer ${customerToken(telegramUserId)}`,
        Accept: "application/json",
        ...(clientIp ? { "X-Forwarded-For": clientIp } : {}),
      },
    });
    return new CustomerApi(ctx);
  }

  async dispose(): Promise<void> {
    await this.ctx.dispose();
  }

  private async post<T>(url: string, data: unknown): Promise<T> {
    const res = await this.ctx.post(url, { data });
    if (!res.ok()) throw new Error(`POST ${url} → ${res.status()}: ${await res.text()}`);
    return (await res.json()) as T;
  }

  /** The buyer's own view of the order (GET /api/me/orders/{id}). */
  async order(id: string): Promise<{ status: string; paid: boolean; totalMinor: number; receivedMinor: number; amountDueMinor: number }> {
    const res = await this.ctx.get(`/api/me/orders/${id}`);
    if (!res.ok()) throw new Error(`GET order → ${res.status()}: ${await res.text()}`);
    return res.json();
  }

  /** «Оплатити» / «Доплатити»: a payment page for what is due now (a live one is reused). */
  startPayment(orderId: string) {
    return this.post<{ invoiceId: string; pageUrl: string; amountMinor: number }>(`/api/me/orders/${orderId}/payment`, {});
  }

  /** «Повідомити, коли з'явиться»: встать в очередь на товар без остатка. */
  subscribe(productId: string, qty = 1) {
    return this.post<{ id: number; status: string; qty: number }>("/api/me/preorders", { productId, qty });
  }

  /** Checkout: Nova Poshta branch (invented, like the seeded orders), paid online in full. */
  placeOrder(name: string, items: { productId: string; quantity: number }[], paymentOptionId: string = PAYMENT_OPTION.full) {
    return this.post<{ orderId: string }>("/api/orders", {
      items,
      customerName: name,
      phone: "+380000000030",
      deliveryMethod: "NOVA_POSHTA",
      npCityRef: "e2e-city",
      npCityName: "Київ",
      npWarehouseRef: "e2e-wh-1",
      npWarehouseName: "Відділення №1 (тест): вул. Вигадана, 1",
      paymentOptionId,
    });
  }
}
