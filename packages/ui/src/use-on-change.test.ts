// @vitest-environment jsdom
import { useState } from "react";
import { describe, expect, it } from "vitest";
import { act, renderHook } from "./test-hook";
import { useOnChange, useOnDepsChange } from "./use-on-change";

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

describe("useOnDepsChange", () => {
  it("срабатывает при смене любого значения и не срабатывает при тех же", () => {
    let a = 1;
    let b = "x";
    let n = 0;
    const h = renderHook(() => useOnDepsChange([a, b], () => n++));
    expect(n).toBe(0);
    h.rerender();
    expect(n).toBe(0);
    b = "y";
    h.rerender();
    expect(n).toBe(1);
    a = 2;
    h.rerender();
    expect(n).toBe(2);
  });
});
