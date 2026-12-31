import { describe, expect, it } from "vitest";
import { axisMoney, bucketLabel, chartModes, hasSeries, isEmptyChart } from "./chart";
import { totalMoney, totalRow, unitCost, withoutSpend } from "./totals";
import type { AdLink, AdMoney, AdRow } from "./types";

const row = (code: string, p: Partial<AdRow> = {}): AdRow => ({ code, clicks: 100, signedIn: 10, checkouts: 5, orders: 3, sales: 2, ...p });
const cash = (code: string, p: Partial<AdMoney> = {}): AdMoney => ({
  code, revenueMinor: 50_000, profitMinor: 20_000, unknownCost: 0, preliminary: false, spendMinor: 10_000, spendDays: 1, ...p,
});
const link = (code: string, p: Partial<AdLink> = {}) => ({ code, placement: "TIKTOK_ADS", system: false, ...p }) as AdLink;

describe("итог по всей рекламе", () => {
  it("складывает все ссылки", () => {
    expect(totalRow([row("a"), row("b", { clicks: 1 })])).toMatchObject({ clicks: 101, orders: 6, sales: 4 });
    expect(totalMoney([cash("a"), cash("b", { spendMinor: null, preliminary: true, unknownCost: 1 })])).toMatchObject({
      revenueMinor: 100_000, profitMinor: 40_000, spendMinor: 10_000, preliminary: true, unknownCost: 1,
    });
  });
  it("расход не вносили нигде — это не ноль", () => {
    expect(totalMoney([cash("a", { spendMinor: null })]).spendMinor).toBeNull();
    expect(totalMoney([cash("a", { spendMinor: 0 })]).spendMinor).toBe(0);
  });
  it("считает платные ссылки без расхода", () => {
    const links = [link("a"), link("b", { placement: "QR" }), link("c", { system: true }), link("d"), link("e")];
    const rows = links.map((l) => row(l.code, l.code === "d" ? { clicks: 0 } : {}));
    const money = links.map((l) => cash(l.code, { spendMinor: l.code === "e" ? 5 : null }));
    expect(withoutSpend(links, rows, money)).toBe(1);
  });
  it("цена перехода без бесплатных ссылок", () => {
    expect(unitCost("clicks", [row("a"), row("qr", { clicks: 900 })], [cash("a"), cash("qr", { spendMinor: null })])).toBe(100);
    expect(unitCost("sales", [row("a", { sales: 0 })], [cash("a")])).toBeNull();
  });
});

describe("общий график", () => {
  const day = (bucket: string) => ({ bucket, revenueMinor: 0, profitMinor: 0, spendMinor: 0 });
  it("деньги — от двух точек и только с правом «Финансы»", () => {
    expect(chartModes([])).toEqual(["clicks", "sales"]);
    expect(chartModes([day("2026-12-29")])).toEqual(["clicks", "sales"]);
    expect(chartModes([day("2026-12-29"), day("2026-12-30")])[0]).toBe("money");
    expect(isEmptyChart("money", [], [day("2026-12-29")])).toBe(true);
    expect(isEmptyChart("clicks", [{ bucket: "2026-12-29", clicks: 1, orders: 0, sales: 0 }], [])).toBe(false);
  });
  it("старый бэкенд точек не присылает", () => {
    expect(hasSeries({})).toBe(false);
    expect(hasSeries({ series: [] })).toBe(true);
  });
  it("подписи", () => {
    expect(bucketLabel("2026-12-29", "DAY")).toBe("29.12");
    expect(bucketLabel("2026-12-28", "WEEK")).toBe("с 28.12");
    expect(bucketLabel("2026-12-29T07", "HOUR")).toBe("07:00");
    expect(axisMoney(80_000)).toBe("800\u00a0₴");
    expect(axisMoney(150_000)).toBe("1,5\u00a0тыс");
  });
});
