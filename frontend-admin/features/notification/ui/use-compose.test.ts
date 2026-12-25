// @vitest-environment jsdom
import { beforeEach, describe, expect, it } from "vitest";
import { act, renderHook } from "@shop/ui/test-hook";
import { useCompose } from "./use-compose";

const KEY = "admin.broadcast.draft.v1";
const saved = () => JSON.parse(localStorage.getItem(KEY) ?? "null");

describe("useCompose — черновик рассылки", () => {
  beforeEach(() => localStorage.clear());

  it("восстанавливает сохранённый черновик и не затирает его при монтировании", () => {
    localStorage.setItem(KEY, JSON.stringify({ texts: { main: "Привіт", uk: "", ru: "", en: "" }, audience: "all", lang: "", withButton: true, buttonText: "Відкрити" }));
    const h = renderHook(() => useCompose());
    expect(h.result.current.values.main).toBe("Привіт");
    expect(h.result.current.values.buttonText).toBe("Відкрити");
    expect(saved()?.texts.main).toBe("Привіт");
  });

  it("без черновика форма пустая и ничего не пишется", () => {
    const h = renderHook(() => useCompose());
    expect(h.result.current.values.main).toBe("");
    expect(localStorage.getItem(KEY)).toBeNull();
  });

  it("правка пишется в черновик", () => {
    const h = renderHook(() => useCompose());
    act(() => h.result.current.setField("main", "Новий текст"));
    h.rerender();
    expect(saved()?.texts.main).toBe("Новий текст");
  });
});
