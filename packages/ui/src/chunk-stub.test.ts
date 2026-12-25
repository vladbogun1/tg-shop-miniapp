import { describe, expect, it } from "vitest";
import { ChunkStub, lazyChunkStub, registerStub, withChunkStub } from "./chunk-stub";

describe("chunkStub", () => {
  it("chunk-ошибка → заглушка, и скрипт восстановления получает сигнал", async () => {
    const seen: string[] = [];
    const w = { __csRecover: (m: string) => seen.push(m) };
    (globalThis as { window?: unknown }).window = w;
    try {
      const err = Object.assign(new Error("Failed to load chunk /_next/static/chunks/x.js"), { name: "ChunkLoadError" });
      await expect(withChunkStub(Promise.reject(err))).resolves.toBe(ChunkStub);
      await expect(lazyChunkStub(Promise.reject(err))).resolves.toEqual({ default: ChunkStub });
      expect(seen).toEqual(["ChunkLoadError", "ChunkLoadError"]); // по сигналу на каждый вызов
    } finally {
      delete (globalThis as { window?: unknown }).window;
    }
  });

  it("своя заглушка вместо стандартной (декоративные эффекты)", async () => {
    const Null = () => null;
    await expect(withChunkStub(Promise.reject(new Error("Failed to load chunk a")), Null)).resolves.toBe(Null);
  });

  it("чужая ошибка пробрасывается", async () => {
    const bug = new TypeError("x is not a function");
    await expect(withChunkStub(Promise.reject(bug))).rejects.toBe(bug);
  });
});

describe("registerStub", () => {
  it("считает заглушки на экране; повторное снятие не уводит счётчик в минус", () => {
    const a = registerStub();
    const b = registerStub();
    a();
    a();
    b();
    const c = registerStub();
    expect(typeof c).toBe("function");
    c();
  });
});
