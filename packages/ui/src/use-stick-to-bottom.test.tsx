// @vitest-environment jsdom
import { act, useRef } from "react";
import { createRoot } from "react-dom/client";
import { beforeEach, expect, it, vi } from "vitest";
import { useStickToBottom } from "./use-stick-to-bottom";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

let grow: () => void = () => {};
let height = 1000;
beforeEach(() => {
  height = 1000;
  vi.stubGlobal(
    "ResizeObserver",
    class {
      constructor(cb: () => void) {
        grow = cb;
      }
      observe() {}
      disconnect() {}
    },
  );
});

function Feed() {
  const ref = useRef<HTMLDivElement>(null);
  useStickToBottom(ref, 1, useRef(false));
  return (
    <div
      ref={(el) => {
        ref.current = el;
        if (el) Object.defineProperties(el, { scrollHeight: { get: () => height, configurable: true }, clientHeight: { value: 400, configurable: true } });
      }}
    >
      <p />
    </div>
  );
}

function feed(): HTMLElement {
  const host = document.createElement("div");
  act(() => createRoot(host).render(<Feed />));
  return host.firstElementChild as HTMLElement;
}

it("событие собственной прокрутки, пришедшее после роста ленты, не отпускает её от низа", () => {
  const el = feed();
  height = 1300;
  el.dispatchEvent(new Event("scroll"));
  grow();
  expect(el.scrollTop).toBe(1300);
});

it("человек отлистал вверх — рост ленты его не сдвигает", () => {
  const el = feed();
  el.scrollTop = 200;
  el.dispatchEvent(new Event("scroll"));
  height = 1300;
  grow();
  expect(el.scrollTop).toBe(200);
});

it("сдвиг на несколько пикселей вверх (WebKit при перерисовке) не отпускает ленту", () => {
  const el = feed();
  el.scrollTop = 598;
  el.dispatchEvent(new Event("scroll"));
  height = 1300;
  el.scrollTop = 595;
  el.dispatchEvent(new Event("scroll"));
  grow();
  expect(el.scrollTop).toBe(1300);
});
