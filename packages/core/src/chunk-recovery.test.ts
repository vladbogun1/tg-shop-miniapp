import vm from "node:vm";

import { afterEach, describe, expect, it } from "vitest";

import { CHUNK_RECOVERY_SCRIPT, holdReload, isChunkError, recoverFromChunkError } from "./chunk-recovery";

type Listener = (e: unknown) => void;
type Step = { type: "error" | "unhandledrejection" | "pagehide" | "beforeunload" | "pageshow" | "input" | "load" | "recover" | "timers"; event?: unknown; ms?: number };
type Options = { stored?: string; hold?: number; lang?: string };

/** Runs the inline script against a fake window; reports reloads, the banner and what sessionStorage ended up holding. */
function exec(events: Step[], { stored, hold, lang = "uk" }: Options = {}) {
  const listeners: Record<string, Listener[]> = {};
  const timers: Array<{ fn: () => void; ms: number }> = [];
  const store = new Map<string, string>(stored === undefined ? [] : [["cs-chunk-reload", stored]]);
  const banners: string[] = [];
  let reloads = 0;
  const sandbox: Record<string, unknown> = {
    addEventListener: (type: string, fn: Listener) => (listeners[type] ??= []).push(fn),
    setTimeout: (fn: () => void, ms: number) => void timers.push({ fn, ms }),
    sessionStorage: {
      getItem: (k: string) => store.get(k) ?? null,
      setItem: (k: string, v: string) => void store.set(k, v),
      removeItem: (k: string) => void store.delete(k),
    },
    location: { reload: () => void reloads++ },
    document: {
      documentElement: { lang },
      body: { appendChild: (el: { text: string }) => void banners.push(el.text) },
      createElement: () => {
        const el = { style: {}, text: "", textContent: "", onclick: null, setAttribute() {}, appendChild(child: { text?: string }) { if (child.text) el.text = child.text; } };
        return el;
      },
      createTextNode: (text: string) => ({ text }),
    },
    Date,
  };
  if (hold) sandbox.__csHold = hold;
  vm.runInNewContext(CHUNK_RECOVERY_SCRIPT, sandbox);
  for (const { type, event, ms } of events) {
    if (type === "timers") timers.splice(0).filter((t) => t.ms <= (ms ?? 3000)).forEach((t) => t.fn());
    else if (type === "recover") (sandbox.__csRecover as (m: string) => void)("ChunkLoadError");
    else for (const fn of listeners[type] ?? []) fn(event);
  }
  return { reloads, banners, store };
}
const run = (events: Step[], options?: Options) => exec(events, options).reloads;

/** A <script> as the browser reports it: parser-inserted ones (in the HTML) carry the async attribute, Turbopack-created ones do not. */
const script = (src: string, inHtml: boolean) => ({ target: { tagName: "SCRIPT", src, hasAttribute: (a: string) => inHtml && a === "async" } });
const ago = (ms: number, count: number) => `${Date.now() - ms}:${count}`;
const chunkRejection = { type: "unhandledrejection" as const, event: { reason: { name: "ChunkLoadError" } } };

describe("CHUNK_RECOVERY_SCRIPT", () => {
  it("Turbopack: reject с ChunkLoadError перезагружает страницу", () => {
    expect(run([{ type: "unhandledrejection", event: { reason: { name: "ChunkLoadError", message: "Failed to load chunk /_next/static/chunks/x.js from module 1" } } }])).toBe(1);
  });

  it("Turbopack: ошибка с текстом «Failed to load chunk» без имени", () => {
    expect(run([{ type: "error", event: { message: "Uncaught Error: Failed to load chunk /_next/static/chunks/x.js" } }])).toBe(1);
  });

  it("Turbopack: модуль без фабрики (старый HTML, новые чанки)", () => {
    expect(run([{ type: "error", event: { message: "Module 123 was instantiated because it was required from module 4, but the module factory is not available." } }])).toBe(1);
  });

  it("<script src=/_next/static/…> с 404 — resource error без сообщения", () => {
    expect(run([{ type: "error", event: script("https://shop.test/_next/static/chunks/old.js", true) }])).toBe(1);
  });

  it("сигнатуры webpack больше не нужны: чужая ошибка «reading 'call'» страницу не перезагружает", () => {
    expect(run([{ type: "error", event: { message: "undefined is not an object (evaluating 'e[n].call')" } }])).toBe(0);
    expect(run([{ type: "error", event: { message: "Cannot read properties of undefined (reading 'call')" } }])).toBe(0);
  });

  it("страница уже уходит (pagehide/beforeunload): отмена загрузки скрипта не перезагружает старый URL", () => {
    const scriptError = { type: "error" as const, event: script("https://shop.test/_next/static/chunks/x.js", true) };
    expect(run([{ type: "pagehide", event: {} }, scriptError])).toBe(0);
    expect(run([{ type: "beforeunload", event: {} }, scriptError])).toBe(0);
  });

  it("чужая ошибка и чужой <script> не перезагружают страницу", () => {
    expect(run([{ type: "error", event: { message: "ReferenceError: foo is not defined" } }])).toBe(0);
    expect(run([{ type: "error", event: script("https://mc.yandex.ru/metrika/tag.js", true) }])).toBe(0);
  });

  it("ленивый чанк (скрипт создал Turbopack): ждём его итоговый ChunkLoadError, а не первый сбой — у Turbopack свои повторы", () => {
    expect(run([{ type: "error", event: script("https://shop.test/_next/static/chunks/lazy.js", false) }])).toBe(0);
    expect(run([{ type: "error", event: script("https://shop.test/_next/static/chunks/lazy.js", false) }, chunkRejection])).toBe(1);
  });

  it("не чаще одного раза в 30 секунд", () => {
    expect(run([chunkRejection, chunkRejection])).toBe(1);
    expect(run([chunkRejection], { stored: ago(5_000, 1) })).toBe(0);
    expect(run([chunkRejection], { stored: ago(60_000, 1) })).toBe(1);
  });

  it("не больше двух перезагрузок за 10 минут: чанк, что висит дольше 30 с, не крутит страницу по кругу", () => {
    expect(run([chunkRejection], { stored: ago(32_000, 1) })).toBe(1);
    expect(run([chunkRejection], { stored: ago(32_000, 2) })).toBe(0);
    expect(run([chunkRejection], { stored: ago(11 * 60_000, 2) })).toBe(1);
    expect(run([chunkRejection], { stored: String(Date.now() - 60_000) })).toBe(1); // the old format (a bare timestamp) counts as one reload
  });

  it("счётчик не сбрасывается по таймеру: сбой через 65 с после загрузки не даёт цикла перезагрузок", () => {
    const r = exec([{ type: "load" }, { type: "timers", ms: 65_000 }], { stored: ago(40_000, 2) });
    expect(r.store.get("cs-chunk-reload")?.endsWith(":2")).toBe(true);
    expect(run([{ type: "load" }, { type: "timers", ms: 65_000 }, chunkRejection], { stored: ago(40_000, 2) })).toBe(0);
  });

  it("tel:/mailto:/tg: дают beforeunload, но страница остаётся: через время и по pageshow восстановление снова работает", () => {
    expect(run([{ type: "beforeunload" }, chunkRejection])).toBe(0);
    expect(run([{ type: "beforeunload" }, { type: "timers" }, chunkRejection])).toBe(1);
    expect(run([{ type: "pagehide" }, { type: "pageshow" }, chunkRejection])).toBe(1);
  });
});

describe("CHUNK_RECOVERY_SCRIPT: заполненная форма и отправка заказа", () => {
  const typed = (tagName: string) => ({ type: "input" as const, event: { target: { tagName } } });

  it("покупатель что-то ввёл: страница сама не перезагружается — вместо этого плашка «Оновити»", () => {
    const r = exec([typed("INPUT"), chunkRejection]);
    expect(r.reloads).toBe(0);
    expect(r.banners).toEqual(["Сторінка застаріла. Оновіть її, щоб продовжити."]);
    expect(r.store.size).toBe(0); // the reload budget was not spent
  });

  it("плашка на языке страницы и показывается один раз", () => {
    expect(exec([typed("TEXTAREA"), chunkRejection, chunkRejection], { lang: "ru-RU" }).banners).toEqual(["Страница устарела. Обновите её, чтобы продолжить."]);
    expect(exec([typed("SELECT"), chunkRejection], { lang: "en" }).banners).toEqual(["This page is out of date. Refresh to continue."]);
  });

  it("событие не от поля ввода — не «ввод»: перезагрузка разрешена", () => {
    expect(run([typed("DIV"), chunkRejection])).toBe(1);
  });

  it("заказ отправляется (holdReload): перезагрузки нет, ключ идемпотентности не теряется", () => {
    const r = exec([chunkRejection], { hold: 1 });
    expect(r.reloads).toBe(0);
    expect(r.banners).toHaveLength(1);
  });

  it("ошибку ловит Error Boundary (нет unhandledrejection): __csRecover перезагружает по тем же правилам", () => {
    expect(run([{ type: "recover" }])).toBe(1);
    expect(run([{ type: "recover" }], { stored: ago(5_000, 1) })).toBe(0);
    expect(run([typed("INPUT"), { type: "recover" }])).toBe(0);
  });
});

describe("isChunkError / recoverFromChunkError / holdReload", () => {
  afterEach(() => void delete (globalThis as { window?: unknown }).window);

  it("опознаёт сбой чанка по имени и по тексту, чужие ошибки — нет", () => {
    expect(isChunkError(Object.assign(new Error("x"), { name: "ChunkLoadError" }))).toBe(true);
    expect(isChunkError(new Error("Failed to load chunk /_next/static/chunks/a.js"))).toBe(true);
    expect(isChunkError(new TypeError("Failed to fetch dynamically imported module: https://a/b.js"))).toBe(true);
    expect(isChunkError(new Error("Cannot read properties of undefined (reading 'call')"))).toBe(false);
    expect(isChunkError(null)).toBe(false);
  });

  it("recoverFromChunkError зовёт скрипт только для сбоя чанка", () => {
    const calls: string[] = [];
    (globalThis as { window?: unknown }).window = { __csRecover: (m: string) => calls.push(m) };
    recoverFromChunkError(new Error("TypeError: x is undefined"));
    expect(calls).toEqual([]);
    recoverFromChunkError(Object.assign(new Error("boom"), { name: "ChunkLoadError" }));
    expect(calls).toEqual(["ChunkLoadError"]);
  });

  it("holdReload считает вложенные удержания и отпускает ровно один раз", () => {
    const w: { __csHold?: number } = {};
    (globalThis as { window?: unknown }).window = w;
    const a = holdReload();
    const b = holdReload();
    expect(w.__csHold).toBe(2);
    a();
    a();
    expect(w.__csHold).toBe(1);
    b();
    expect(w.__csHold).toBe(0);
  });

  it("без window (сервер, тесты на node) — безопасные заглушки", () => {
    expect(() => holdReload()()).not.toThrow();
    expect(() => recoverFromChunkError(new Error("ChunkLoadError"))).not.toThrow();
  });
});
