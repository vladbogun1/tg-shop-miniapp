import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CHECKOUT_TIMEOUT_MS, createHttpClient, REQUEST_TIMEOUT_MS } from "./http";

/** fetch, который не отвечает никогда и реагирует только на abort — как зависший бэкенд. */
function hangingFetch() {
  return vi.fn((_url: string, init?: RequestInit) =>
    new Promise<Response>((_resolve, reject) => {
      if (init?.signal?.aborted) reject(new DOMException("aborted", "AbortError"));
      init?.signal?.addEventListener("abort", () => reject(new DOMException("aborted", "AbortError")));
    })
  );
}

const client = () => createHttpClient({ baseUrl: "http://x", getToken: () => null, messages: { offline: () => "OFFLINE" } });

beforeEach(() => vi.useFakeTimers());
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("http timeout", () => {
  it("зависший GET через 15 с даёт тот же ApiError(status 0), что и обрыв сети", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const p = client().get("/api/x");
    const assertion = expect(p).rejects.toMatchObject({ name: "ApiError", status: 0, message: "OFFLINE" });
    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS);
    await assertion;
  });

  it("до таймаута запрос ещё ждёт", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    let settled = false;
    client().get("/api/x").catch(() => (settled = true));
    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS - 1);
    expect(settled).toBe(false);
    await vi.advanceTimersByTimeAsync(1);
    expect(settled).toBe(true);
  });

  it("заказ (Idempotency-Key) ждёт дольше обычного POST и не повторяется", async () => {
    const f = hangingFetch();
    vi.stubGlobal("fetch", f);
    let order = false;
    let plain = false;
    client().post("/api/orders", {}, { "Idempotency-Key": "k" }).catch(() => (order = true));
    client().post("/api/other", {}).catch(() => (plain = true));
    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS);
    expect([order, plain]).toEqual([false, true]);
    await vi.advanceTimersByTimeAsync(CHECKOUT_TIMEOUT_MS - REQUEST_TIMEOUT_MS);
    expect(order).toBe(true);
    expect(f).toHaveBeenCalledTimes(2); // ни одного повтора
  });

  it("тело ответа, которое зависло на полпути, тоже обрывается", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn((_u: string, init?: RequestInit) =>
        Promise.resolve({
          ok: true,
          status: 200,
          text: () =>
            new Promise<string>((_r, reject) =>
              init?.signal?.addEventListener("abort", () => reject(new DOMException("aborted", "AbortError")))
            ),
        } as unknown as Response)
      )
    );
    const assertion = expect(client().get("/api/x")).rejects.toMatchObject({ status: 0 });
    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS);
    await assertion;
  });

  it("быстрый ответ работает и таймер снимается", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => new Response(JSON.stringify({ a: 1 }), { status: 200 })));
    await expect(client().get("/api/x")).resolves.toEqual({ a: 1 });
    expect(vi.getTimerCount()).toBe(0);
  });

  it("HTTP-ошибка сервера остаётся ApiError со своим статусом", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => new Response(JSON.stringify({ code: "X", message: "m" }), { status: 409 })));
    await expect(client().get("/api/x")).rejects.toMatchObject({ status: 409, code: "X" });
  });
});

describe("http: версия и конфликт", () => {
  it("PATCH несёт версию и ключ и ждёт как команда с ключом", async () => {
    const f = vi.fn((_u: string, _init?: RequestInit) => Promise.resolve(new Response("{}", { status: 200 })));
    vi.stubGlobal("fetch", f);
    await client().patch("/api/x", { a: 1 }, { "If-Match": "3", "Idempotency-Key": "k" });
    const init = f.mock.calls[0]![1]!;
    expect(init.method).toBe("PATCH");
    expect((init.headers as Headers).get("If-Match")).toBe("3");
    expect((init.headers as Headers).get("Idempotency-Key")).toBe("k");
  });

  it("подробности конфликта из тела ответа доходят до вызывающего", async () => {
    const body = { message: "Уже изменили", code: "VERSION_CONFLICT", currentVersion: 7, changedFields: ["p1-a0|QTY"] };
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(new Response(JSON.stringify(body), { status: 409 }))));
    await expect(client().post("/api/x", {})).rejects.toMatchObject({
      message: "Уже изменили",
      code: "VERSION_CONFLICT",
      details: { currentVersion: 7, changedFields: ["p1-a0|QTY"] },
    });
  });

  it("ошибка без тела остаётся ошибкой с пустыми подробностями", async () => {
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(new Response("", { status: 502 }))));
    await expect(client().get("/api/x")).rejects.toMatchObject({ status: 502, details: {} });
  });
});

describe("http: signal вызывающего", () => {
  it("отмена вызывающим обрывает запрос сразу и снимает таймер", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const ac = new AbortController();
    const { fetchWithTimeout } = await import("./fetch-timeout");
    const p = fetchWithTimeout("http://x/y", { signal: ac.signal }, 15_000);
    const assertion = expect(p).rejects.toMatchObject({ name: "AbortError" });
    ac.abort();
    await assertion;
    expect(vi.getTimerCount()).toBe(0);
  });

  it("уже отменённый signal не даёт отправить запрос", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const { fetchWithTimeout } = await import("./fetch-timeout");
    const ac = new AbortController();
    ac.abort();
    await expect(fetchWithTimeout("http://x/y", { signal: ac.signal }, 1000)).rejects.toMatchObject({ name: "AbortError" });
  });

  it("таймаут отличим от отмены: FetchTimeoutError", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const { fetchWithTimeout, FetchTimeoutError } = await import("./fetch-timeout");
    const p = fetchWithTimeout("http://x/y", { signal: new AbortController().signal }, 500);
    const assertion = expect(p).rejects.toBeInstanceOf(FetchTimeoutError);
    await vi.advanceTimersByTimeAsync(500);
    await assertion;
  });
});


describe("http: заголовки команды", () => {
  const head = { "Idempotency-Key": "k-1", "If-Match": "7" };

  it("удаление и загрузка файла несут ключ и версию, файл остаётся файлом", async () => {
    const fetchMock = vi.fn((_url: string, _init: RequestInit) => Promise.resolve(new Response("{}", { status: 200 })));
    vi.stubGlobal("fetch", fetchMock);
    const c = createHttpClient({ baseUrl: "http://x", getToken: () => null });
    await c.del("/api/paper", head);
    await c.upload("/api/paper", new File(["x"], "a.pdf"), undefined, head);
    for (const [, init] of fetchMock.mock.calls) {
      const sent = new Headers(init.headers);
      expect([sent.get("Idempotency-Key"), sent.get("If-Match")]).toEqual(["k-1", "7"]);
    }
    const upload = fetchMock.mock.calls[1][1];
    expect(upload.body).toBeInstanceOf(FormData);
    expect(new Headers(upload.headers).has("Content-Type")).toBe(false);
  });
});

describe("http onFailure", () => {
  const failing = (status: number, body: unknown) =>
    vi.fn(() => Promise.resolve(new Response(JSON.stringify(body), { status })));

  it("сообщает о неудачном запросе и отдаёт вызывающему ту же ошибку", async () => {
    vi.stubGlobal("fetch", failing(409, { message: "Нет в наличии", code: "OUT_OF_STOCK" }));
    const seen: unknown[] = [];
    const c = createHttpClient({ baseUrl: "http://x", getToken: () => null, onFailure: (f) => seen.push(f) });
    await expect(c.post("/api/orders", {})).rejects.toMatchObject({ status: 409, code: "OUT_OF_STOCK" });
    expect(seen).toEqual([expect.objectContaining({ method: "POST", path: "/api/orders", status: 409, code: "OUT_OF_STOCK", timeout: false })]);
  });

  it("таймаут помечен отдельно от обрыва сети; сбой наблюдателя не меняет ошибку", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const seen: { timeout: boolean; status: number }[] = [];
    const c = createHttpClient({
      baseUrl: "http://x",
      getToken: () => null,
      onFailure: (f) => {
        seen.push(f);
        throw new Error("observer broke");
      },
    });
    const p = c.get("/api/x");
    const assertion = expect(p).rejects.toMatchObject({ name: "ApiError", status: 0 });
    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS);
    await assertion;
    expect(seen).toEqual([expect.objectContaining({ status: 0, timeout: true })]);

    vi.stubGlobal("fetch", vi.fn(() => Promise.reject(new TypeError("Failed to fetch"))));
    await expect(c.get("/api/y")).rejects.toMatchObject({ status: 0 });
    expect(seen[1]).toMatchObject({ status: 0, timeout: false });
  });

  it("зависшее чтение тела — тоже таймаут, а не обрыв сети", async () => {
    vi.stubGlobal("fetch", vi.fn((_url: string, init: RequestInit) => {
      const body = new ReadableStream({
        start: (c) => init.signal?.addEventListener("abort", () => c.error(new DOMException("aborted", "AbortError"))),
      });
      return Promise.resolve(new Response(body, { status: 200 }));
    }));
    const onFailure = vi.fn();
    const c = createHttpClient({ baseUrl: "http://x", getToken: () => null, onFailure });
    const assertion = expect(c.get("/api/slow-body")).rejects.toMatchObject({ name: "ApiError", status: 0 });
    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS);
    await assertion;
    expect(onFailure).toHaveBeenCalledWith(expect.objectContaining({ status: 0, timeout: true }));
  });

  it("загрузка с прогрессом (XHR): таймаут тоже помечен как таймаут", async () => {
    class TimingOutXhr {
      upload = {};
      ontimeout: (() => void) | null = null;
      open() {}
      setRequestHeader() {}
      send() {
        queueMicrotask(() => this.ontimeout?.());
      }
    }
    vi.stubGlobal("XMLHttpRequest", TimingOutXhr);
    const onFailure = vi.fn();
    const c = createHttpClient({ baseUrl: "http://x", getToken: () => null, onFailure });
    await expect(c.upload("/api/files", new File(["x"], "a.jpg"), () => {})).rejects.toMatchObject({ status: 0 });
    expect(onFailure).toHaveBeenCalledWith(expect.objectContaining({ method: "POST", path: "/api/files", status: 0, timeout: true }));
  });

  it("успешный запрос наблюдатель не видит", async () => {
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(new Response("{}", { status: 200 }))));
    const onFailure = vi.fn();
    await createHttpClient({ baseUrl: "http://x", getToken: () => null, onFailure }).get("/api/ok");
    expect(onFailure).not.toHaveBeenCalled();
  });
});
