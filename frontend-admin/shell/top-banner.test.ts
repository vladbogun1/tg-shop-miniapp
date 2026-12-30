import { describe, expect, it } from "vitest";
import { topBanner } from "./top-banner";

const base = { pathname: "/", fullscreen: false, updateReady: false, loading: false, unseen: 1, recap: false };

describe("topBanner", () => {
  it("shows the news before the offers", () => {
    expect(topBanner(base)).toBe("whats-new");
    expect(topBanner({ ...base, unseen: 0 })).toBe("offers");
  });

  it("leaves the screen to «Обновить приложение»", () => {
    expect(topBanner({ ...base, updateReady: true })).toBe("none");
    expect(topBanner({ ...base, updateReady: true, unseen: 0 })).toBe("none");
  });

  it("puts the unseen year recap before the news", () => {
    expect(topBanner({ ...base, recap: true })).toBe("recap");
    expect(topBanner({ ...base, recap: true, fullscreen: true })).toBe("offers");
    expect(topBanner({ ...base, recap: true, updateReady: true })).toBe("none");
  });

  it("stays out of the full-screen review and of its own page", () => {
    expect(topBanner({ ...base, fullscreen: true })).toBe("offers");
    expect(topBanner({ ...base, pathname: "/whats-new" })).toBe("offers");
  });

  it("holds the offers only while the answer is on its way", () => {
    expect(topBanner({ ...base, unseen: 0, loading: true })).toBe("none");
  });
});
