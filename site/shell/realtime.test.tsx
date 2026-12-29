// @vitest-environment jsdom
import { act } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { POLL_INTERVAL } from "@shop/core/query";
import { type OrderAccess, OrderAccessProvider } from "@/lib/order-access";
import { useOrderRealtime } from "./realtime";

const socket = vi.hoisted(() => vi.fn(() => ({ disconnect: () => {} })));
vi.mock("@/lib/ws", () => ({ connectOrderChat: socket }));

let visible = "visible";
const append = vi.fn();
const messages = vi.fn(async () => [{ id: "1" }]);

function Probe() {
  useOrderRealtime("o1", true, append);
  return null;
}

async function mount(guest: boolean) {
  const access = { api: { messages }, page: (id: string) => id, guest } as unknown as OrderAccess;
  const root = createRoot(document.createElement("div"));
  await act(async () => root.render(<OrderAccessProvider value={access}><Probe /></OrderAccessProvider>));
  return () => act(async () => root.unmount());
}
const pass = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));

beforeEach(() => {
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.useFakeTimers();
  vi.clearAllMocks();
  visible = "visible";
  vi.spyOn(document, "visibilityState", "get").mockImplementation(() => visible as DocumentVisibilityState);
});
afterEach(() => vi.useRealTimers());

it("a guest's chat asks for messages while the tab is visible, without a socket", async () => {
  const unmount = await mount(true);
  expect(append).toHaveBeenCalledTimes(1);
  await pass(POLL_INTERVAL.chat);
  expect(messages).toHaveBeenCalledTimes(2);
  visible = "hidden";
  await pass(POLL_INTERVAL.chat * 3);
  expect(messages).toHaveBeenCalledTimes(2);
  expect(socket).not.toHaveBeenCalled();
  visible = "visible";
  await unmount();
  await pass(POLL_INTERVAL.chat * 3);
  expect(messages).toHaveBeenCalledTimes(2);
});

it("a signed-in customer's chat keeps the socket and does not poll", async () => {
  await mount(false);
  await pass(POLL_INTERVAL.chat * 2);
  expect(socket).toHaveBeenCalledTimes(1);
  expect(messages).not.toHaveBeenCalled();
});
