import { describe, expect, it } from "vitest";
import { firstQty, goodsRows, goodsWishes } from "./goods-start";

const variant = (id: string, name: string, stock: number) => ({ id, name, stock });

describe("новая поставка с выбранным товаром", () => {
  it("товар без вариантов — одна строка и одна штука", () => {
    const rows = goodsRows({ title: "Мышь", stock: 3, variants: [] });
    expect(rows).toEqual([{ variantId: null, name: "Мышь", stock: 3 }]);
    expect(goodsWishes("p1", rows, firstQty(rows))).toEqual([{ productId: "p1", variantId: undefined, qty: 1 }]);
  });

  it("варианты заранее не выбраны: в поставку идут только названные", () => {
    const rows = goodsRows({ title: "Кейкапы", stock: 5, variants: [variant("a", "Белые", 5), variant("b", "Чёрные", 0)] });
    expect(goodsWishes("p1", rows, firstQty(rows))).toEqual([]);
    expect(goodsWishes("p1", rows, [0, 4])).toEqual([{ productId: "p1", variantId: "b", qty: 4 }]);
  });
});
