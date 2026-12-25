import { act, createElement, type ReactElement } from "react";
import { createRoot, type Root } from "react-dom/client";

/**
 * Минимальный прогон хука в jsdom без testing-library: `render(() => hook())` → `result.current`,
 * `rerender()` с новыми аргументами через замыкание. Только для тестов (`// @vitest-environment jsdom`).
 */
(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

export function renderHook<T>(hook: () => T): { result: { current: T }; rerender: () => void; unmount: () => void; renders: () => number } {
  const result = { current: undefined as T };
  let renders = 0;
  function Probe(): ReactElement | null {
    result.current = hook();
    renders++;
    return null;
  }
  const el = document.createElement("div");
  const root: Root = createRoot(el);
  act(() => root.render(createElement(Probe)));
  return {
    result,
    rerender: () => act(() => root.render(createElement(Probe))),
    unmount: () => act(() => root.unmount()),
    renders: () => renders,
  };
}

export { act };
