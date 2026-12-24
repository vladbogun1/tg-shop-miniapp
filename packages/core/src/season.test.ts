import { describe, expect, it } from "vitest";
import { activeSeason, NEW_YEAR_FROM, NEW_YEAR_UNTIL, parseSeasonForce, seasonScript } from "./season";

describe("New Year window (Kyiv, UTC+2 in winter)", () => {
  it("starts at 20.12 00:00 Kyiv", () => {
    expect(activeSeason(Date.parse("2026-12-19T21:59:59Z"))).toBeNull();
    expect(activeSeason(Date.parse("2026-12-19T22:00:00Z"))).toBe("newyear");
  });

  it("covers the whole of 14.01 and ends at 15.01 00:00 Kyiv", () => {
    expect(activeSeason(Date.parse("2027-01-14T21:59:59Z"))).toBe("newyear");
    expect(activeSeason(Date.parse("2027-01-14T22:00:00Z"))).toBeNull();
  });

  it("force overrides the dates", () => {
    expect(activeSeason(Date.parse("2026-12-17T12:00:00Z"), "newyear")).toBe("newyear");
    expect(activeSeason(Date.parse("2026-12-31T12:00:00Z"), "off")).toBeNull();
  });

  it("parseSeasonForce accepts only the known values", () => {
    expect(parseSeasonForce("newyear")).toBe("newyear");
    expect(parseSeasonForce("off")).toBe("off");
    expect(parseSeasonForce("yes")).toBeNull();
    expect(parseSeasonForce(undefined)).toBeNull();
  });
});

describe("seasonScript (inline <head>)", () => {
  const run = (src: string, t: number, search = "", cookie = "") => {
    const attrs: Record<string, string> = {};
    const doc = { cookie, documentElement: { setAttribute: (k: string, v: string) => (attrs[k] = v) } };
    class FakeDate {
      getTime() {
        return t;
      }
    }
    const win: Record<string, unknown> = {};
    new Function("document", "Date", "location", "window", src)(doc, FakeDate, { search }, win);
    return { on: attrs["data-event"], cookie: doc.cookie, kept: win.__csSeason };
  };

  it("follows the visitor's clock", () => {
    expect(run(seasonScript(), NEW_YEAR_FROM - 1).on).toBeUndefined();
    expect(run(seasonScript(), NEW_YEAR_FROM).on).toBe("newyear");
    // kept on window too, so pageSeason() can put the attribute back after a client re-render of <html>
    expect(run(seasonScript(), NEW_YEAR_FROM).kept).toBe("newyear");
    expect(run(seasonScript(), NEW_YEAR_UNTIL).on).toBeUndefined();
  });

  it("obeys the server force", () => {
    expect(run(seasonScript("newyear"), 0).on).toBe("newyear");
    expect(run(seasonScript("off"), NEW_YEAR_FROM, "?season=newyear").on).toBeUndefined();
  });

  it("?season= previews and remembers it in the cookie", () => {
    const r = run(seasonScript(), 0, "?a=1&season=newyear");
    expect(r.on).toBe("newyear");
    expect(r.cookie).toMatch(/^cs-season=newyear;/);
    expect(run(seasonScript(), 0, "", "x=1; cs-season=newyear").on).toBe("newyear");
    expect(run(seasonScript(), NEW_YEAR_FROM, "", "cs-season=off").on).toBeUndefined();
  });

  it("?season=auto drops the preview and follows the dates again", () => {
    const r = run(seasonScript(), 0, "?season=auto", "cs-season=newyear");
    expect(r.on).toBeUndefined();
    expect(r.cookie).toMatch(/^cs-season=;max-age=0/);
  });
});
