import { describe, expect, it } from "vitest";
import { fieldOf, newUnit, oldPrices, oldRows, overPrice, typeIn, type Typed } from "./old-stock";
import type { SupplyOldGoods } from "./types";

const goods = (productId: string, over: Partial<SupplyOldGoods> = {}): SupplyOldGoods => ({
  lots: [1], productId, variantId: null, title: `Мышь ${productId}`, variant: null, picture: null, units: 2, gone: 0, unitMinor: null, priceMinor: 100_000, archived: false, ...over,
});
const none: Typed = new Map();

describe("закупка старых остатков", () => {
  const a = goods("a");
  const b = goods("b", { unitMinor: 40_000, variant: "Белый" });

  it("на сервер уходит только изменённое", () => {
    expect(oldPrices([a, b], none)).toEqual({ prices: [], bad: 0 });
    expect(fieldOf(b, none)).toBe("400.00");
    const typed = typeIn(typeIn(none, [a], "350,5"), [b], "400");
    expect(oldPrices([a, b], typed).prices).toEqual([{ lots: [1], productId: "a", variantId: null, wasMinor: null, unitMinor: 35_050 }]);
  });

  it("пустое поле у известной цены значит «не знаем», у неизвестной ничего не меняет", () => {
    expect(newUnit(b, typeIn(none, [b], ""))).toBeNull();
    expect(newUnit(a, typeIn(none, [a], " "))).toBeUndefined();
    expect(newUnit(a, typeIn(none, [a], "0"))).toBe(0);
  });

  it("непонятное число не теряется молча", () => {
    expect(oldPrices([a, b], typeIn(none, [a, b], "12.345"))).toEqual({ prices: [], bad: 2 });
  });

  it("цена, изменённая другим админом, отцепляет вписанное", () => {
    const typed = typeIn(none, [a], "350");
    expect(newUnit({ ...a, unitMinor: 30_000 }, typed)).toBeUndefined();
  });

  it("фильтр и слова сужают вместе", () => {
    expect(oldRows([a, b], "MISSING", "")).toEqual([a]);
    expect(oldRows([a, b], "ALL", "белый мышь")).toEqual([b]);
  });

  it("закупка не ниже розницы заметна", () => {
    expect(overPrice(a, 100_000)).toBe(true);
    expect(overPrice(a, 99_999)).toBe(false);
    expect(overPrice(a, null)).toBe(false);
  });
});
