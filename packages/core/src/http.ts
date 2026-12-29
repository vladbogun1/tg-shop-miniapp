/**
 * The fetch wrapper both apps use.
 *
 * <p>They each had their own near-identical copy, so a fix to error handling only ever landed in
 * one of them. The differences that actually matter — where the token lives, and what to do on a
 * 401 — are injected instead of forked.
 */

import { nowMs } from "./time";
import { ApiError, type ErrorParams } from "./errors";
import { FetchTimeoutError, fetchWithTimeout } from "./fetch-timeout";
import { asResponse, XHR_TIMEOUT, xhrSend } from "./xhr-upload";

/**
 * Сколько ждём ответа. Обычный запрос — 15 с: дольше человек уже не ждёт, а «нет связи / повторить»
 * лучше вечной загрузки. Оформление заказа (запрос с Idempotency-Key) ходит к платёжному провайдеру и
 * НП — ему 45 с; повтор безопасен благодаря ключу, но делает его человек кнопкой, а не клиент сам.
 * Загрузка файла — 60 с (фото по мобильной сети). Автоповторов нет: POST повторять нельзя, а у GET
 * повтор уже есть в react-query.
 */
export const REQUEST_TIMEOUT_MS = 15_000;
export const CHECKOUT_TIMEOUT_MS = 45_000;
export const UPLOAD_TIMEOUT_MS = 60_000;
/** The server downloads and renders something before it answers (photo import by link). */
export const SLOW_TIMEOUT_MS = 60_000;

/**
 * Wording the client produces itself, when there is no response to read one from.
 *
 * These used to be Russian literals, which meant a Ukrainian customer whose phone lost signal
 * mid-checkout was told about it in Russian — and that is exactly the moment they are reading
 * carefully. The customer app passes translated ones; the admin panel keeps the defaults.
 */
export interface HttpMessages {
  /** The request never reached the server (no signal, backend down). */
  offline: () => string;
  /** 401/403 with no message in the body. */
  unauthorized: () => string;
  /** Any other failure with no message in the body; receives the status code. */
  http: (status: number) => string;
}

/**
 * Functions, not strings: the client is built once at module load, and the customer can change
 * the language afterwards. Reading the wording at throw time is what keeps it in step.
 */
const RU_MESSAGES: HttpMessages = {
  offline: () => "Не удалось связаться с сервером",
  unauthorized: () => "Сессия истекла, войдите снова",
  http: (status) => `Ошибка ${status}`,
};

/** A request that ended in an {@link ApiError}, as told to {@link HttpClientOptions.onFailure}. */
export interface RequestFailure {
  method: string;
  /** With the query string: the listener decides what of it may be kept. */
  path: string;
  /** 0 — no answer at all (no signal, timeout, connection dropped half-way). */
  status: number;
  code?: string;
  /** No answer because our own time limit ran out. */
  timeout: boolean;
  ms: number;
}

export interface HttpClientOptions {
  /** Origin WITHOUT a trailing /api — request paths already start with "/api/...". */
  baseUrl: string;
  /** Current bearer token, or null when unauthenticated. */
  getToken: () => string | null;
  /**
   * Called on 401/403 so the app can drop the session and show a login screen. `code` is the
   * error code from the body (e.g. TWO_FACTOR_REQUIRED) — the admin panel tells «not signed in»
   * from «signed in, but this action is not allowed» by it and keeps the session on the latter.
   * `path` — the request path ("/api/admin/..."): the admin panel's telemetry reports which call was refused.
   */
  onUnauthorized?: (status: number, code?: string, path?: string) => void;
  /** Hears about every failed request (the error journal). Only watches: the caller gets the same error either way. */
  onFailure?: (failure: RequestFailure) => void;
  /**
   * Language to ask the server to answer in, as a BCP-47 tag. Sent as `Accept-Language` on every
   * request — including the unauthenticated ones, which is the only way the promo check in the
   * cart can answer in the right language.
   */
  getLocale?: () => string;
  /** Таймаут обычного запроса, мс (по умолчанию {@link REQUEST_TIMEOUT_MS}). */
  timeoutMs?: number;
  /** Overrides for the client's own wording; defaults are Russian (the admin panel's language). */
  messages?: Partial<HttpMessages>;
  /**
   * Fetch credentials mode. The website authenticates with HttpOnly cookies and passes "include";
   * the bearer-token apps leave it unset (browser default).
   */
  credentials?: RequestCredentials;
}

export interface HttpClient {
  readonly baseUrl: string;
  get<T>(path: string): Promise<T>;
  /** {@code timeoutMs} — for a call known to be slow (a server-side download, a render); default {@link REQUEST_TIMEOUT_MS}. */
  post<T>(path: string, body?: unknown, headers?: Record<string, string>, timeoutMs?: number): Promise<T>;
  patch<T>(path: string, body?: unknown, headers?: Record<string, string>): Promise<T>;
  put<T>(path: string, body?: unknown): Promise<T>;
  del<T>(path: string, headers?: Record<string, string>): Promise<T>;
  /**
   * Multipart upload of one file. With {@code onProgress} (share sent, 0…1) it goes through XMLHttpRequest — fetch has
   * no upload progress; without it, or where XHR is missing, through fetch. Errors are the same either way.
   */
  upload<T>(path: string, file: File, onProgress?: (sent: number) => void, headers?: Record<string, string>): Promise<T>;
  /**
   * Last-chance PUT while the page is hidden or closed: `keepalive` lets the request outlive the page.
   * Fire and forget — no 401 handling, no retry (there is no page left to react), errors are swallowed.
   */
  putOnUnload(path: string, body: unknown): void;
  /**
   * The same for POST (the admin panel's telemetry flush, also on `pagehide`): `keepalive`, the bearer token in the
   * header (`sendBeacon` cannot carry one), no 401 handling, errors swallowed. Keep the body under ~60 KB — browsers
   * refuse bigger keepalive bodies.
   */
  postOnUnload(path: string, body: unknown): void;
  /** Turns a server-relative path (e.g. a signed /api/media link) into an absolute URL. */
  absolute(path: string | null | undefined): string | null;
}

/** Strips a trailing slash and a trailing "/api" so "host/api" never yields "/api/api/...". */
export function normalizeBaseUrl(raw: string | undefined, fallback: string): string {
  return (raw ?? fallback).replace(/\/$/, "").replace(/\/api$/, "");
}

export function createHttpClient(options: HttpClientOptions): HttpClient {
  const { baseUrl, getToken, onUnauthorized, onFailure, getLocale, credentials } = options;
  const defaultTimeout = options.timeoutMs ?? REQUEST_TIMEOUT_MS;
  const texts: HttpMessages = { ...RU_MESSAGES, ...options.messages };

  function buildHeaders(init: RequestInit, extraHeaders?: Record<string, string>): Headers {
    const headers = new Headers(init.headers);
    headers.set("Accept", "application/json");
    const isFormData = init.body instanceof FormData;
    if (init.body && !isFormData && !headers.has("Content-Type")) {
      headers.set("Content-Type", "application/json");
    }
    const token = getToken();
    if (token) headers.set("Authorization", `Bearer ${token}`);
    const locale = getLocale?.();
    if (locale) headers.set("Accept-Language", locale);
    if (extraHeaders) {
      for (const [k, v] of Object.entries(extraHeaders)) headers.set(k, v);
    }
    return headers;
  }

  /** Throws ApiError for 401/403 (after notifying onUnauthorized) and any other non-2xx. */
  async function throwIfFailed(res: Response, path: string): Promise<void> {
    if (res.status === 401 || res.status === 403) {
      const failure = await failureOf(res, texts.unauthorized());
      onUnauthorized?.(res.status, failure.code, path);
      throw new ApiError(failure.message, res.status, failure.code, failure.params, failure.details);
    }
    if (!res.ok) {
      const failure = await failureOf(res, texts.http(res.status));
      throw new ApiError(failure.message, res.status, failure.code, failure.params, failure.details);
    }
  }

  /** Runs a request and tells {@link HttpClientOptions.onFailure} if it failed; the error passes through unchanged. */
  async function observed<T>(method: string, path: string, run: (timedOut: () => void) => Promise<T>): Promise<T> {
    const startedAt = nowMs();
    let timeout = false;
    try {
      return await run(() => {
        timeout = true;
      });
    } catch (e) {
      if (e instanceof ApiError) {
        try {
          onFailure?.({ method, path, status: e.status, code: e.code, timeout, ms: nowMs() - startedAt });
        } catch {
          /* a broken listener must not replace the real error */
        }
      }
      throw e;
    }
  }

  function request<T>(
    path: string,
    init: RequestInit = {},
    extraHeaders?: Record<string, string>,
    timeoutMs: number = extraHeaders?.["Idempotency-Key"] ? Math.max(defaultTimeout, CHECKOUT_TIMEOUT_MS) : defaultTimeout
  ): Promise<T> {
    return observed(init.method ?? "GET", path, (timedOut) => send<T>(path, init, extraHeaders, timeoutMs, timedOut));
  }

  async function send<T>(
    path: string,
    init: RequestInit,
    extraHeaders: Record<string, string> | undefined,
    timeoutMs: number,
    timedOut: () => void
  ): Promise<T> {
    const headers = buildHeaders(init, extraHeaders);

    let timed: Awaited<ReturnType<typeof fetchWithTimeout>>;
    try {
      timed = await fetchWithTimeout(
        `${baseUrl}${path}`,
        { ...init, headers, ...(credentials ? { credentials } : {}) },
        timeoutMs
      );
    } catch (e) {
      if (e instanceof FetchTimeoutError) timedOut();
      // Network error / timeout / backend offline — status 0 lets callers tell it apart from an HTTP error.
      throw new ApiError(texts.offline(), 0);
    }

    // The timer also covers reading the body: a response that stalls half-way is a hang too.
    try {
      return await readResponse<T>(timed.res, path);
    } catch (e) {
      if (timed.timedOut()) timedOut();
      throw e;
    } finally {
      timed.done();
    }
  }

  /** Errors (401/403 → onUnauthorized) and the JSON body of an answer, the same for fetch and XHR. */
  async function readResponse<T>(res: Response, path: string): Promise<T> {
    try {
      await throwIfFailed(res, path);
      if (res.status === 204) return undefined as T;
      const text = await res.text();
      if (!text) return undefined as T;
      return JSON.parse(text) as T;
    } catch (e) {
      if (e instanceof ApiError || e instanceof SyntaxError) throw e;
      throw new ApiError(texts.offline(), 0); // aborted mid-body
    }
  }

  /** Upload with a progress callback: XHR, the same headers, timeout and error handling as {@link request}. */
  function uploadTracked<T>(path: string, form: FormData, onProgress: (sent: number) => void, extraHeaders?: Record<string, string>): Promise<T> {
    return observed("POST", path, (timedOut) => sendTracked<T>(path, form, onProgress, extraHeaders, timedOut));
  }

  async function sendTracked<T>(
    path: string,
    form: FormData,
    onProgress: (sent: number) => void,
    extraHeaders: Record<string, string> | undefined,
    timedOut: () => void
  ): Promise<T> {
    let answer: { status: number; text: string };
    try {
      answer = await xhrSend({
        url: `${baseUrl}${path}`,
        body: form,
        headers: buildHeaders({ body: form }, extraHeaders),
        withCredentials: credentials === "include",
        timeoutMs: UPLOAD_TIMEOUT_MS,
        onProgress,
      });
    } catch (e) {
      if (e instanceof Error && e.message === XHR_TIMEOUT) timedOut();
      throw new ApiError(texts.offline(), 0);
    }
    return readResponse<T>(asResponse(answer.status, answer.text), path);
  }

  /** Fire-and-forget keepalive request (see {@link HttpClient.putOnUnload}). */
  function sendOnUnload(method: "PUT" | "POST", path: string, body: unknown): void {
    try {
      void fetch(`${baseUrl}${path}`, {
        method,
        keepalive: true,
        body: JSON.stringify(body),
        headers: buildHeaders({ headers: { "Content-Type": "application/json" } }),
        ...(credentials ? { credentials } : {}),
      }).catch(() => {
        /* the next launch re-reads the server state */
      });
    } catch {
      /* fetch unavailable */
    }
  }

  async function failureOf(
    res: Response,
    fallback: string
  ): Promise<{ message: string; code?: string; params?: ErrorParams; details?: Record<string, unknown> }> {
    try {
      const { message, error, code, params, ...details } = (await res.json()) as {
        message?: string;
        error?: string;
        code?: string;
        params?: ErrorParams;
        [detail: string]: unknown;
      };
      return { message: message || error || fallback, code, params, details };
    } catch {
      return { message: fallback };
    }
  }

  return {
    baseUrl,
    get: <T,>(path: string) => request<T>(path, { method: "GET" }),
    post: <T,>(path: string, body?: unknown, headers?: Record<string, string>, timeoutMs?: number) =>
      timeoutMs === undefined
        ? request<T>(path, { method: "POST", body: body === undefined ? undefined : JSON.stringify(body) }, headers)
        : request<T>(path, { method: "POST", body: body === undefined ? undefined : JSON.stringify(body) }, headers, timeoutMs),
    patch: <T,>(path: string, body?: unknown, headers?: Record<string, string>) =>
      request<T>(path, { method: "PATCH", body: body === undefined ? undefined : JSON.stringify(body) }, headers),
    put: <T,>(path: string, body?: unknown) =>
      request<T>(path, {
        method: "PUT",
        body: body === undefined ? undefined : JSON.stringify(body),
      }),
    del: <T,>(path: string, headers?: Record<string, string>) => request<T>(path, { method: "DELETE" }, headers),
    upload: <T,>(path: string, file: File, onProgress?: (sent: number) => void, headers?: Record<string, string>) => {
      const form = new FormData();
      form.append("file", file);
      // Content-Type is intentionally not set: the browser adds the multipart boundary.
      if (onProgress && typeof XMLHttpRequest !== "undefined") return uploadTracked<T>(path, form, onProgress, headers);
      return request<T>(path, { method: "POST", body: form }, headers, UPLOAD_TIMEOUT_MS);
    },
    putOnUnload: (path, body) => sendOnUnload("PUT", path, body),
    postOnUnload: (path, body) => sendOnUnload("POST", path, body),
    absolute: (path) => {
      if (!path) return null;
      if (/^https?:\/\//i.test(path)) return path;
      if (path.startsWith("/")) return `${baseUrl}${path}`;
      return path;
    },
  };
}

/**
 * A key that makes a retried checkout safe: the server returns the order it already created for
 * this key instead of placing a second one. Generated per checkout attempt, not per request.
 */
export function newIdempotencyKey(): string {
  const cryptoObj = typeof globalThis !== "undefined" ? globalThis.crypto : undefined;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return cryptoObj.randomUUID();
  }
  // Нет randomUUID (небезопасный origin): по ключу гость восстанавливает заказ, угадываемым он быть не должен.
  const bytes = globalThis.crypto.getRandomValues(new Uint8Array(16));
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}
