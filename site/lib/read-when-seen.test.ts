import { beforeEach, expect, test, vi } from "vitest";
import { readWhenSeen } from "./read-when-seen";

let show: (isIntersecting: boolean) => void;
let tab: { visibilityState: string };
let visibilityChanged: () => void;
const element = () => ({}) as Element;
const settled = () => new Promise((r) => setTimeout(r, 0));

beforeEach(() => {
  tab = { visibilityState: "visible" };
  vi.stubGlobal(
    "IntersectionObserver",
    class {
      constructor(callback: (entries: { isIntersecting: boolean }[]) => void) {
        show = (isIntersecting) => callback([{ isIntersecting }]);
      }
      observe() {}
      disconnect() {}
    },
  );
  vi.stubGlobal(
    "document",
    Object.assign(tab, {
      addEventListener: (_: string, listener: () => void) => (visibilityChanged = listener),
      removeEventListener: () => {},
    }),
  );
});

test("a chat below the screen or in a hidden tab is not read", async () => {
  const read = vi.fn(async () => {});
  void readWhenSeen(element(), read);
  show(false);
  await settled();
  expect(read).not.toHaveBeenCalled();

  tab.visibilityState = "hidden";
  show(true);
  await settled();
  expect(read).not.toHaveBeenCalled();

  tab.visibilityState = "visible";
  visibilityChanged();
  await settled();
  expect(read).toHaveBeenCalledTimes(1);
});

test("several messages before the chat is seen are one request, the next message is another", async () => {
  const chat = element();
  const read = vi.fn(async () => {});
  const upToOlder = vi.fn(async () => {});
  void readWhenSeen(chat, upToOlder);
  void readWhenSeen(chat, read);
  show(true);
  await settled();
  expect(upToOlder).not.toHaveBeenCalled();
  expect(read).toHaveBeenCalledTimes(1);

  void readWhenSeen(chat, read);
  show(true);
  await settled();
  expect(read).toHaveBeenCalledTimes(2);
});
