// @vitest-environment jsdom
import { useState } from "react";
import { describe, expect, it } from "vitest";
import { act, renderHook } from "./test-hook";
import { useOnChange } from "./use-on-change";

describe("useOnChange", () => {
  it("не срабатывает на первом рендере, срабатывает на каждую смену, может ставить состояние", () => {
    let source = "a";
    const calls: string[] = [];
    const h = renderHook(() => {
      const [seen, setSeen] = useState("none");
      useOnChange(source, (next, prev) => {
        calls.push(`${prev}>${next}`);
        setSeen(next);
      });
      return seen;
    });
    expect(calls).toEqual([]);
    expect(h.result.current).toBe("none");
    source = "b";
    h.rerender();
    source = "a";
    h.rerender();
    expect(calls).toEqual(["a>b", "b>a"]);
    expect(h.result.current).toBe("a");
    h.rerender();
    expect(calls).toHaveLength(2);
    act(() => {});
  });
});
