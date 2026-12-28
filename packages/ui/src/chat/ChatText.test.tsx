// @vitest-environment jsdom
import { act } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ChatText, type ChatTextTexts } from "./ChatText";
import { ReplyButton, ReplyStrip } from "./Reply";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const texts: ChatTextTexts = {
  copy: (l) => `copy ${l}`,
  copied: "copied",
  copyFailed: "failed",
  track: "track",
  kind: { iban: "IBAN", card: "card", ttn: "ttn", taxId: "tax", phone: "phone", recipient: "to", purpose: "for", promo: "promo", code: "code" },
};
const TEXT = "Картка: 4242 4242 4242 4242\nВаш ТТН 59000000000001 вже їде, тел 0671234567 або https://example.test/a";

function mount(node: React.ReactNode) {
  const host = document.createElement("div");
  document.body.append(host);
  act(() => createRoot(host).render(node));
  return host;
}
afterEach(() => document.body.replaceChildren());

describe("ChatText", () => {
  it("у каждой кнопки и ссылки есть data-analytics, и в нём нет значений из сообщения", () => {
    const host = mount(
      <>
        <ChatText text={TEXT} texts={texts} renderOrder={(t) => t.raw} renderProduct={(_, f) => f} />
        <ReplyButton label="reply" onClick={() => {}} />
        <ReplyStrip title="t" text="x" cancelLabel="c" onCancel={() => {}} />
      </>,
    );
    const taps = Array.from(host.querySelectorAll("a,button"));
    expect(taps.length).toBeGreaterThanOrEqual(7);
    for (const el of taps) expect(el.getAttribute("data-analytics")).toMatch(/^chat-[a-z]+([:-][a-zA-Z]+)?$/);
  });

  it("нажатие копирует номер без пробелов и показывает «Скопировано»", async () => {
    const writeText = vi.fn(async () => {});
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    const host = mount(<ChatText text={TEXT} texts={texts} renderOrder={(t) => t.raw} renderProduct={(_, f) => f} />);
    await act(async () => host.querySelector<HTMLButtonElement>('[data-analytics="chat-copy:card"]')!.click());
    expect(writeText).toHaveBeenCalledWith("4242424242424242");
    expect(host.textContent).toContain("copied");
  });

  it("ссылки и отслеживание идут через onOpenLink приложения", () => {
    const open = vi.fn();
    const host = mount(<ChatText text={TEXT} texts={texts} onOpenLink={open} renderOrder={(t) => t.raw} renderProduct={(_, f) => f} />);
    act(() => host.querySelector<HTMLAnchorElement>('[data-analytics="chat-link"]')!.click());
    act(() => host.querySelector<HTMLAnchorElement>('[data-analytics="chat-track"]')!.click());
    expect(open.mock.calls.map((c) => c[0])).toEqual(["https://example.test/a", expect.stringContaining("59000000000001")]);
  });
});
