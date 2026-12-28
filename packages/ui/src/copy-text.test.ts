// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { copyText } from "./copy-text";

function clipboard(value: unknown) {
  Object.defineProperty(navigator, "clipboard", { value, configurable: true });
}
function execCommand(result: () => boolean) {
  const seen: string[] = [];
  document.execCommand = vi.fn(() => {
    seen.push((document.activeElement as HTMLTextAreaElement).value);
    return result();
  });
  return seen;
}

afterEach(() => clipboard(undefined));

describe("copyText", () => {
  it("uses the clipboard API when it works", async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    clipboard({ writeText });
    const seen = execCommand(() => true);
    expect(await copyText("abc")).toBe(true);
    expect(writeText).toHaveBeenCalledWith("abc");
    expect(seen).toEqual([]);
  });

  it("falls back when the API refuses or is missing, and cleans up", async () => {
    const seen = execCommand(() => true);
    clipboard({ writeText: vi.fn().mockRejectedValue(new Error("NotAllowedError")) });
    expect(await copyText("one")).toBe(true);
    clipboard(undefined);
    expect(await copyText("two")).toBe(true);
    expect(seen).toEqual(["one", "two"]);
    expect(document.querySelector("textarea")).toBeNull();
  });

  it("says so when nothing worked", async () => {
    execCommand(() => false);
    expect(await copyText("x")).toBe(false);
    execCommand(() => {
      throw new Error("no");
    });
    expect(await copyText("x")).toBe(false);
    expect(document.querySelector("textarea")).toBeNull();
  });
});
