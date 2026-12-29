import { describe, expect, it } from "vitest";
import { parsePriceMinor, planPriceEdit } from "./quick-edit";
import { product } from "./test-helpers";

describe("быстрая правка цены", () => {
  it("цена — гривны с запятой или точкой, больше нуля", () => {
    expect(parsePriceMinor("1 250,50")).toBe(125050);
    expect(parsePriceMinor("99.9")).toBe(9990);
    expect(parsePriceMinor("0")).toBeNull();
    expect(parsePriceMinor("abc")).toBeNull();
  });
  it("шлёт только цену и ту, что видел админ", () => {
    expect(planPriceEdit(product({ priceMinor: 10000 }), 12000)).toEqual({ ok: true, noop: false, body: { priceMinor: 12000, expectedPriceMinor: 10000 } });
  });
  it("та же цена — сохранять нечего", () => {
    expect(planPriceEdit(product({ priceMinor: 10000 }), 10000)).toMatchObject({ ok: true, noop: true });
  });
  it("цена не выше «старой цены»", () => {
    const p = product({ priceMinor: 10000, compareAtMinor: 15000 });
    expect(planPriceEdit(p, 15000).ok).toBe(false);
    expect(planPriceEdit(p, 14000).ok).toBe(true);
  });
});
