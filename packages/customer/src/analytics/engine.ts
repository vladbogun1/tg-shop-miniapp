/**
 * Журнал событий покупателя: один движок для Mini App и сайта. Отличается только политика
 * (`AnalyticsPolicy`): куда слать, чем подписывать, сколько хранить.
 *
 * Гарантии (общие для обоих приложений):
 *   - ничего здесь не ломает экран: каждый путь обёрнут, сбои глотаются;
 *   - буфер переживает перезагрузку (localStorage), но ограничен;
 *   - отправка пачками, а при скрытии/закрытии вкладки — сразу (`keepalive`);
 *   - пишем что нажали и где, никогда — что набрали: значения полей в буфер не попадают.
 *
 * Имена событий, поля и форма тела запроса — контракт с бэкендом (StructuredEvents); менять их
 * нельзя, не поменяв бэкенд.
 */
import { setCaughtSink } from "@shop/core/caught-error";
import { describeCaught, describeError, reportable } from "@shop/core/client-error";
import type { RequestFailure } from "@shop/core/http";
import { localStore, sessionStore, type SafeStorage } from "@shop/core/storage";
import { now } from "@shop/core/time";
import { describeTap } from "@shop/ui/tap";

export interface ClientEvent {
  event: string;
  target?: string;
  path?: string;
  meta?: string;
  clientTime: string;
}

export interface AnalyticsPolicy {
  /** Ключи localStorage/sessionStorage: у приложений свои, чтобы буферы не смешивались. */
  keys: { buffer: string; session: string; anon?: string };
  /** Потолок буфера = потолок пачки на бэкенде для этого канала; сверх него старые события отбрасываются. */
  maxBuffered: number;
  /** Куда и с чем отправлять; `null` — пока некому приписать события (Mini App без токена). */
  request: () => { url: string; headers: Record<string, string>; credentials?: RequestCredentials } | null;
  /** Новый идентификатор, если `crypto.randomUUID` нет (старые WebView). */
  fallbackId: () => string;
  /** Что вернуть, если хранилище недоступно совсем. */
  unavailableId: string;
  /** Сведения о клиенте для строки ошибки (Mini App: платформа и версия Telegram). */
  errorRuntime?: () => Record<string, unknown>;
}

export interface Analytics {
  track: (event: string, target?: string, meta?: string) => void;
  flush: (keepalive?: boolean) => Promise<void>;
  start: () => () => void;
  /**
   * An error React caught in an error boundary (`kind`: "boundary" / "global") — it never reaches
   * `window`, so without this the crash screen leaves no trace. Sent at once: the next thing the
   * customer often does is close the tab.
   */
  reportCaught: (error: unknown, kind: string) => void;
  /** A request that failed (wired as the HTTP client's `onFailure`). */
  reportApiFailure: (failure: RequestFailure) => void;
}

/** A path segment that is an id (UUID or a long number), so the same endpoint groups into one report line. */
const PATH_ID = /^([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|\d{4,})$/i;

/**
 * The journal line of a failed request: `api 500 POST /api/me/orders/:id/payment PAYMENT_FAILED`.
 * The query string is dropped — it may hold what the customer typed (search). 401/403 are left out:
 * a guest's `/api/me/*` answers them all the time and the session refresh handles them. So is a 404 of
 * `/api/products/:id` (that is how the cart learns that a product was taken off sale) and of
 * `/api/public/products/by-slug/…` (a chat message may link to a product that is gone).
 */
export function apiFailureEvent(f: RequestFailure, runtime?: Record<string, unknown>): { target: string; meta: string } | null {
  if (f.status === 401 || f.status === 403) return null;
  const segments = f.path.split("?")[0].split("/");
  const ref = segments.find((s) => PATH_ID.test(s));
  const path = segments.map((s) => (PATH_ID.test(s) ? ":id" : s)).join("/");
  const status = f.timeout ? "timeout" : String(f.status);
  if (f.status === 404 && (path === "/api/products/:id" || path.startsWith("/api/public/products/by-slug/"))) return null;
  const target = `api ${status} ${f.method} ${path}${f.code ? ` ${f.code}` : ""}`;
  return { target: target.slice(0, 200), meta: JSON.stringify({ kind: "api", ms: Math.round(f.ms), ref: ref?.slice(0, 36), ...runtime }) };
}

const FLUSH_INTERVAL_MS = 15_000;

function storedId(storage: SafeStorage, key: string, policy: AnalyticsPolicy): string {
  try {
    const existing = storage.getItem(key);
    if (existing) return existing;
    const fresh =
      typeof crypto !== "undefined" && "randomUUID" in crypto ? crypto.randomUUID() : policy.fallbackId();
    storage.setItem(key, fresh);
    return fresh;
  } catch {
    return policy.unavailableId;
  }
}

export function createAnalytics(policy: AnalyticsPolicy): Analytics {
  let buffer: ClientEvent[] = [];
  let started = false;
  let flushing = false;

  const persist = () => {
    try {
      localStore.setItem(policy.keys.buffer, JSON.stringify(buffer));
    } catch {
      /* приватный режим / квота — буфер в памяти всё равно работает */
    }
  };

  let restored = false;
  /** Once per page; also before the first event when `start()` never ran (the root error screen). */
  const restore = () => {
    if (restored) return;
    restored = true;
    try {
      const raw = localStore.getItem(policy.keys.buffer);
      if (raw) buffer = (JSON.parse(raw) as ClientEvent[]).slice(-policy.maxBuffered);
    } catch {
      buffer = [];
    }
  };

  /** Записывает одно событие. Дёшево и синхронно: только добавляет в локальный буфер. */
  const track = (event: string, target?: string, meta?: string) => {
    try {
      restore();
      buffer.push({
        event,
        target,
        path: typeof location === "undefined" ? undefined : location.pathname,
        meta,
        clientTime: now().toISOString(),
      });
      if (buffer.length > policy.maxBuffered) buffer = buffer.slice(-policy.maxBuffered);
      persist();
    } catch {
      /* инструментация не должна ломать экран */
    }
  };

  /** Отправляет буфер. 4xx — сервер эту пачку не примет никогда, её отбрасываем; 5xx и сеть — события возвращаются. */
  const flush = async (keepalive = false): Promise<void> => {
    if (flushing || buffer.length === 0) return;
    const req = policy.request();
    if (!req) return;
    const batch = buffer;
    buffer = [];
    persist();
    flushing = true;
    try {
      const anon = policy.keys.anon ? { anonId: storedId(localStore, policy.keys.anon, policy) } : {};
      const res = await fetch(req.url, {
        method: "POST",
        keepalive,
        ...(req.credentials ? { credentials: req.credentials } : {}),
        headers: { "Content-Type": "application/json", ...req.headers },
        body: JSON.stringify({ ...anon, sessionId: storedId(sessionStore, policy.keys.session, policy), events: batch }),
      });
      if (!res.ok && res.status >= 500) throw new Error(String(res.status));
    } catch {
      buffer = [...batch, ...buffer].slice(-policy.maxBuffered);
      persist();
    } finally {
      flushing = false;
    }
  };

  /** Ставит слушатели один раз. Безопасно вызывать из каждого монтирования. */
  const start = (): (() => void) => {
    if (started || typeof window === "undefined") return () => {};
    started = true;
    restore();

    const onClick = (e: MouseEvent) => {
      try {
        const tap = describeTap(e);
        if (tap) track("click", tap.label, tap.meta);
      } catch {
        /* инструментация не должна ломать экран */
      }
    };
    const onFailure = (e: ErrorEvent | PromiseRejectionEvent) => {
      try {
        const err = describeError(e, policy.errorRuntime?.());
        if (!reportable(err)) return;
        track("error", err.message, err.meta);
      } catch {
        /* инструментация не должна ломать экран */
      }
    };
    const onHide = () => {
      if (document.visibilityState === "hidden") void flush(true);
    };
    const onPageHide = () => void flush(true);

    document.addEventListener("click", onClick, { capture: true, passive: true });
    window.addEventListener("error", onFailure);
    window.addEventListener("unhandledrejection", onFailure);
    setCaughtSink(reportCaught); // also takes crashes announced before the start
    document.addEventListener("visibilitychange", onHide);
    window.addEventListener("pagehide", onPageHide);
    const timer = setInterval(() => void flush(), FLUSH_INTERVAL_MS);
    return () => {
      clearInterval(timer);
      document.removeEventListener("click", onClick, { capture: true });
      window.removeEventListener("error", onFailure);
      window.removeEventListener("unhandledrejection", onFailure);
      setCaughtSink(null);
      document.removeEventListener("visibilitychange", onHide);
      window.removeEventListener("pagehide", onPageHide);
      started = false;
    };
  };

  const reportCaught = (error: unknown, kind: string) => {
    try {
      const err = describeCaught(error, kind, policy.errorRuntime?.());
      if (!reportable(err)) return;
      track("error", err.message, err.meta);
      void flush(true);
    } catch {
      /* инструментация не должна ломать экран */
    }
  };

  const reportApiFailure = (failure: RequestFailure) => {
    try {
      const line = apiFailureEvent(failure, policy.errorRuntime?.());
      if (line && reportable({ message: line.target, meta: line.meta })) track("error", line.target, line.meta);
    } catch {
      /* инструментация не должна ломать экран */
    }
  };

  return { track, flush, start, reportCaught, reportApiFailure };
}
