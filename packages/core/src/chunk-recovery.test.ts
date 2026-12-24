import vm from "node:vm";

import { describe, expect, it } from "vitest";

import { CHUNK_RECOVERY_SCRIPT } from "./chunk-recovery";

type Listener = (e: unknown) => void;
type Step = { type: "error" | "unhandledrejection" | "pagehide" | "beforeunload" | "pageshow" | "timers"; event?: unknown };

/** Runs the inline script against a fake window and returns how many reloads it asked for. `stored` is what sessionStorage held. */
function run(events: Step[], stored?: string) {
  const listeners: Record<string, Listener[]> = {};
  const timers: Array<() => void> = [];
  const store = new Map<string, string>(stored === undefined ? [] : [["cs-chunk-reload", stored]]);
  let reloads = 0;
  const sandbox = {
    addEventListener: (type: string, fn: Listener) => (listeners[type] ??= []).push(fn),
    setTimeout: (fn: () => void) => void timers.push(fn),
    sessionStorage: { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => void store.set(k, v) },
    location: { reload: () => void reloads++ },
    Date,
  };
  vm.runInNewContext(CHUNK_RECOVERY_SCRIPT, sandbox);
  for (const { type, event } of events) {
    if (type === "timers") timers.splice(0).forEach((fn) => fn());
    else for (const fn of listeners[type] ?? []) fn(event);
  }
  return reloads;
}

/** A <script> as the browser reports it: parser-inserted ones (in the HTML) carry the async attribute, Turbopack-created ones do not. */
const script = (src: string, inHtml: boolean) => ({ target: { tagName: "SCRIPT", src, hasAttribute: (a: string) => inHtml && a === "async" } });
const ago = (ms: number, count: number) => `${Date.now() - ms}:${count}`;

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

  it("webpack: старые сигнатуры продолжают работать", () => {
    expect(run([{ type: "error", event: { message: "undefined is not an object (evaluating 'e[n].call')" } }])).toBe(1);
    expect(run([{ type: "error", event: { message: "Loading chunk 42 failed." } }])).toBe(1);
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
    expect(run([{ type: "error", event: script("https://shop.test/_next/static/chunks/lazy.js", false) }, { type: "unhandledrejection", event: { reason: { name: "ChunkLoadError" } } }])).toBe(1);
  });

  it("не чаще одного раза в 30 секунд", () => {
    const e = { type: "unhandledrejection" as const, event: { reason: { name: "ChunkLoadError" } } };
    expect(run([e, e])).toBe(1);
    expect(run([e], ago(5_000, 1))).toBe(0);
    expect(run([e], ago(60_000, 1))).toBe(1);
  });

  it("не больше двух перезагрузок за 10 минут: чанк, что висит дольше 30 с, не крутит страницу по кругу", () => {
    const e = { type: "unhandledrejection" as const, event: { reason: { name: "ChunkLoadError" } } };
    expect(run([e], ago(32_000, 1))).toBe(1);
    expect(run([e], ago(32_000, 2))).toBe(0);
    expect(run([e], ago(11 * 60_000, 2))).toBe(1);
    expect(run([e], String(Date.now() - 60_000))).toBe(1); // the old format (a bare timestamp) counts as one reload
  });

  it("tel:/mailto:/tg: дают beforeunload, но страница остаётся: через время и по pageshow восстановление снова работает", () => {
    const e = { type: "unhandledrejection" as const, event: { reason: { name: "ChunkLoadError" } } };
    expect(run([{ type: "beforeunload" }, e])).toBe(0);
    expect(run([{ type: "beforeunload" }, { type: "timers" }, e])).toBe(1);
    expect(run([{ type: "pagehide" }, { type: "pageshow" }, e])).toBe(1);
  });
});
