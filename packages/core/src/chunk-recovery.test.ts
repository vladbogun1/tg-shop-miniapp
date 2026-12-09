import vm from "node:vm";

import { describe, expect, it } from "vitest";

import { CHUNK_RECOVERY_SCRIPT } from "./chunk-recovery";

type Listener = (e: unknown) => void;

/** Runs the inline script against a fake window and returns how many reloads it asked for. */
function run(events: Array<{ type: "error" | "unhandledrejection" | "pagehide" | "beforeunload"; event: unknown }>, storedAt?: number) {
  const listeners: Record<string, Listener[]> = {};
  const store = new Map<string, string>(storedAt === undefined ? [] : [["cs-chunk-reload", String(storedAt)]]);
  let reloads = 0;
  const sandbox = {
    addEventListener: (type: string, fn: Listener) => (listeners[type] ??= []).push(fn),
    sessionStorage: { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => void store.set(k, v) },
    location: { reload: () => void reloads++ },
    Date,
  };
  vm.runInNewContext(CHUNK_RECOVERY_SCRIPT, sandbox);
  for (const { type, event } of events) for (const fn of listeners[type] ?? []) fn(event);
  return reloads;
}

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
    expect(run([{ type: "error", event: { target: { tagName: "SCRIPT", src: "https://shop.test/_next/static/chunks/old.js" } } }])).toBe(1);
  });

  it("webpack: старые сигнатуры продолжают работать", () => {
    expect(run([{ type: "error", event: { message: "undefined is not an object (evaluating 'e[n].call')" } }])).toBe(1);
    expect(run([{ type: "error", event: { message: "Loading chunk 42 failed." } }])).toBe(1);
  });

  it("страница уже уходит (pagehide/beforeunload): отмена загрузки скрипта не перезагружает старый URL", () => {
    const scriptError = { type: "error" as const, event: { target: { tagName: "SCRIPT", src: "https://shop.test/_next/static/chunks/x.js" } } };
    expect(run([{ type: "pagehide", event: {} }, scriptError])).toBe(0);
    expect(run([{ type: "beforeunload", event: {} }, scriptError])).toBe(0);
  });

  it("чужая ошибка и чужой <script> не перезагружают страницу", () => {
    expect(run([{ type: "error", event: { message: "ReferenceError: foo is not defined" } }])).toBe(0);
    expect(run([{ type: "error", event: { target: { tagName: "SCRIPT", src: "https://mc.yandex.ru/metrika/tag.js" } } }])).toBe(0);
  });

  it("не чаще одного раза в 30 секунд", () => {
    const e = { type: "unhandledrejection" as const, event: { reason: { name: "ChunkLoadError" } } };
    expect(run([e, e])).toBe(1);
    expect(run([e], Date.now() - 5_000)).toBe(0);
    expect(run([e], Date.now() - 60_000)).toBe(1);
  });
});
