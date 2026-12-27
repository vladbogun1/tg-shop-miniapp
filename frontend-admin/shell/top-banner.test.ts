import { describe, expect, it } from "vitest";
import { topBanner } from "./top-banner";

const base = { pathname: "/", fullscreen: false, updateReady: false, loading: false, unseen: 1 };

describe("topBanner", () => {
  it("shows the news before the offers", () => {
    expect(topBanner(base)).toBe("whats-new");
    expect(topBanner({ ...base, unseen: 0 })).toBe("offers");
  });

  it("does not tell about a version this page has not loaded yet", () => {
    expect(topBanner({ ...base, updateReady: true })).toBe("offers");
  });

  it("stays out of the full-screen review and of its own page", () => {
    expect(topBanner({ ...base, fullscreen: true })).toBe("offers");
    expect(topBanner({ ...base, pathname: "/whats-new" })).toBe("offers");
  });

  it("holds the offers only while the answer is on its way", () => {
    expect(topBanner({ ...base, unseen: 0, loading: true })).toBe("none");
  });
});
