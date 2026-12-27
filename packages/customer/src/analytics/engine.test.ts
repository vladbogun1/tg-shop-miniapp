import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { apiFailureEvent, createAnalytics, type AnalyticsPolicy } from "./engine";
import { announceCaught } from "@shop/core/caught-error";
import { addToCartEvent, checkoutStartEvent, compareEvent, orderCreatedEvent, productViewEvent } from "./events";

const miniPolicy = (token: string | null): AnalyticsPolicy => ({
  keys: { buffer: "t-buf", session: "t-sid" },
  maxBuffered: 3,
  request: () => (token ? { url: "/api/me/analytics", headers: { Authorization: `Bearer ${token}` } } : null),
  fallbackId: () => "fallback",
  unavailableId: "none",
});

const sitePolicy: AnalyticsPolicy = {
  keys: { buffer: "t-sbuf", session: "t-ssid", anon: "t-aid" },
  maxBuffered: 50,
  request: () => ({ url: "/api/public/analytics", headers: {}, credentials: "include" }),
  fallbackId: () => "fallback",
  unavailableId: "none",
};

describe("analytics engine", () => {
  const fetchMock = vi.fn();
  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    fetchMock.mockReset();
    fetchMock.mockResolvedValue({ ok: true, status: 200 });
  });
  afterEach(() => vi.unstubAllGlobals());

  it("Mini App: тело {sessionId, events}, Bearer, без anonId; без токена не шлёт и не теряет события", async () => {
    let token: string | null = null;
    const a = createAnalytics({ ...miniPolicy("x"), request: () => miniPolicy(token).request() });
    a.track("checkout_start");
    await a.flush();
    expect(fetchMock).not.toHaveBeenCalled();
    token = "tok";
    await a.flush(true);
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/me/analytics");
    expect(init.keepalive).toBe(true);
    expect(init.headers).toEqual({ "Content-Type": "application/json", Authorization: "Bearer tok" });
    expect(init.credentials).toBeUndefined();
    const body = JSON.parse(init.body);
    expect(Object.keys(body)).toEqual(["sessionId", "events"]);
    expect(body.events[0].event).toBe("checkout_start");
  });

  it("сайт: тело {anonId, sessionId, events} и credentials include", async () => {
    const a = createAnalytics(sitePolicy);
    a.track("view");
    await a.flush();
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/public/analytics");
    expect(init.credentials).toBe("include");
    expect(Object.keys(JSON.parse(init.body))).toEqual(["anonId", "sessionId", "events"]);
  });

  it("буфер ограничен политикой, 5xx возвращает события, 4xx отбрасывает", async () => {
    const a = createAnalytics(miniPolicy("tok"));
    for (let i = 0; i < 5; i++) a.track(`e${i}`);
    fetchMock.mockResolvedValueOnce({ ok: false, status: 503 });
    await a.flush();
    fetchMock.mockResolvedValueOnce({ ok: false, status: 400 });
    await a.flush();
    await a.flush();
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(JSON.parse(fetchMock.mock.calls[0][1].body).events.map((e: { event: string }) => e.event)).toEqual(["e2", "e3", "e4"]);
    expect(JSON.parse(fetchMock.mock.calls[1][1].body).events).toHaveLength(3);
  });
});

describe("analytics events", () => {
  it("форма событий — контракт с бэкендом", () => {
    expect(productViewEvent("p1")).toEqual(["product_view", undefined, '{"productId":"p1"}']);
    expect(addToCartEvent("p1", null, 2)).toEqual(["add_to_cart", undefined, '{"productId":"p1","variantId":null,"qty":2}']);
    expect(compareEvent("compare_open", undefined, 3)).toEqual(["compare_open", undefined, '{"count":3}']);
    expect(orderCreatedEvent("o1")[2]).toBe('{"orderId":"o1"}');
    expect(checkoutStartEvent()).toEqual(["checkout_start", undefined, undefined]);
  });
});

describe("журнал ошибок", () => {
  const fetchMock = vi.fn();
  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    fetchMock.mockReset();
    fetchMock.mockResolvedValue({ ok: true, status: 200 });
  });
  afterEach(() => vi.unstubAllGlobals());

  it("падение в error boundary пишется как error и уходит сразу (keepalive)", async () => {
    const a = createAnalytics(sitePolicy);
    a.reportCaught(new TypeError("boom-boundary"), "boundary");
    await Promise.resolve();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [, init] = fetchMock.mock.calls[0];
    expect(init.keepalive).toBe(true);
    const ev = JSON.parse(init.body).events[0];
    expect(ev.event).toBe("error");
    expect(ev.target).toBe("TypeError: boom-boundary");
    expect(JSON.parse(ev.meta).kind).toBe("boundary");
  });

  it("строка неудачного запроса: id в пути склеены, query отброшен, 401/403 не пишутся", () => {
    expect(
      apiFailureEvent({ method: "POST", path: "/api/me/orders/4a04a157-bbe9-4075-9320-80fcda235522/payment", status: 500, code: "PAYMENT_FAILED", timeout: false, ms: 812.4 }),
    ).toEqual({
      target: "api 500 POST /api/me/orders/:id/payment PAYMENT_FAILED",
      meta: '{"kind":"api","ms":812,"ref":"4a04a157-bbe9-4075-9320-80fcda235522"}',
    });
    expect(apiFailureEvent({ method: "GET", path: "/api/search?q=секрет", status: 0, timeout: true, ms: 15000 })?.target).toBe(
      "api timeout GET /api/search",
    );
    expect(apiFailureEvent({ method: "GET", path: "/api/me/cart", status: 401, timeout: false, ms: 5 })).toBeNull();
    expect(apiFailureEvent({ method: "GET", path: "/api/me/cart", status: 403, timeout: false, ms: 5 })).toBeNull();
    // корзина так узнаёт, что товар снят с продажи: это ответ, а не сбой
    expect(apiFailureEvent({ method: "GET", path: "/api/products/4a04a157-bbe9-4075-9320-80fcda235522", status: 404, timeout: false, ms: 5 })).toBeNull();
    expect(apiFailureEvent({ method: "GET", path: "/api/x", status: 500, timeout: false, ms: 5 }, { tg: "ios" })?.meta).toBe('{"kind":"api","ms":5,"tg":"ios"}');
    // ссылка из чата на снятый товар — тоже ответ
    expect(apiFailureEvent({ method: "GET", path: "/api/public/products/by-slug/mouse", status: 404, timeout: false, ms: 5 })).toBeNull();
    // id — только целый сегмент: число внутри слага остаётся
    expect(apiFailureEvent({ method: "GET", path: "/api/public/products/mouse-2024", status: 404, timeout: false, ms: 5 })?.target).toBe(
      "api 404 GET /api/public/products/mouse-2024",
    );
    expect(apiFailureEvent({ method: "GET", path: "/api/np/warehouses/12345/x", status: 502, timeout: false, ms: 5 })?.target).toBe(
      "api 502 GET /api/np/warehouses/:id/x",
    );
  });

  it("одинаковая ошибка запроса пишется не больше 3 раз за страницу", async () => {
    const a = createAnalytics(sitePolicy);
    const f = { method: "GET", path: "/api/np/cities-dup", status: 502, timeout: false, ms: 1 };
    for (let i = 0; i < 5; i++) a.reportApiFailure(f);
    await a.flush();
    const events = JSON.parse(fetchMock.mock.calls[0][1].body).events as { target: string }[];
    expect(events.filter((e) => e.target === "api 502 GET /api/np/cities-dup")).toHaveLength(3);
  });
});

describe("экран ошибки → журнал через событие окна", () => {
  const fetchMock = vi.fn();
  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    fetchMock.mockReset();
    fetchMock.mockResolvedValue({ ok: true, status: 200 });
    vi.stubGlobal("window", new EventTarget());
    vi.stubGlobal("document", Object.assign(new EventTarget(), { visibilityState: "visible" }));
  });
  afterEach(() => vi.unstubAllGlobals());

  it("announceCaught доходит до запущенного журнала", async () => {
    const a = createAnalytics(sitePolicy);
    const stop = a.start();
    announceCaught(new Error("page-crash"), "boundary");
    await Promise.resolve();
    const ev = JSON.parse(fetchMock.mock.calls[0][1].body).events.at(-1);
    expect([ev.event, ev.target]).toEqual(["error", "Error: page-crash"]);
    stop();
  });

  // Mini App: журнал стартует в эффекте Providers (родитель), а эффект экрана ошибки (ребёнок) идёт раньше.
  it("падение до старта журнала ждёт и уходит при start()", async () => {
    announceCaught(new Error("first-render-crash"), "boundary");
    expect(fetchMock).not.toHaveBeenCalled();
    const a = createAnalytics(sitePolicy);
    const stop = a.start();
    await Promise.resolve();
    const events = fetchMock.mock.calls.flatMap((c) => JSON.parse(c[1].body).events);
    expect(events.map((e: { target: string }) => e.target)).toContain("Error: first-render-crash");
    stop();
    // после stop() журнал больше не слушает — новое падение снова ждёт следующего старта
    fetchMock.mockClear();
    announceCaught(new Error("after-stop"), "boundary");
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
