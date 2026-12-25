// @vitest-environment jsdom
import { describe, expect, it } from "vitest";
import { act, renderHook } from "./test-hook";
import { useStateFrom } from "./use-state-from";

describe("useStateFrom", () => {
  it("сбрасывается при смене источника, в том числе A → B → A", () => {
    let source = "a";
    const h = renderHook(() => useStateFrom(source, () => `init-${source}`));
    expect(h.result.current[0]).toBe("init-a");
    act(() => h.result.current[1]("edited"));
    expect(h.result.current[0]).toBe("edited");
    h.rerender(); // источник тот же — правка не теряется
    expect(h.result.current[0]).toBe("edited");
    source = "b";
    h.rerender();
    expect(h.result.current[0]).toBe("init-b");
    act(() => h.result.current[1]("edited-b"));
    source = "a";
    h.rerender();
    expect(h.result.current[0]).toBe("init-a");
  });

  it("не зацикливается и не рендерит лишнего при стабильном источнике", () => {
    const h = renderHook(() => useStateFrom(1, () => ({ n: 1 })));
    const before = h.renders();
    h.rerender();
    expect(h.renders() - before).toBe(1);
  });
});
