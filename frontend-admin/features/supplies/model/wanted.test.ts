import { describe, expect, it } from "vitest";
import type { Demand } from "@/features/procurement";
import { chosen, setPick, togglePick, wanted, wantedCount, type Picked } from "./wanted";

const row = (productId: string, over: Partial<Demand> = {}) => ({ productId, variantId: null, title: `Мышь ${productId}`, variantName: null, stock: 0, people: 1, units: 1, openBatchId: null, ...over }) as Demand;
const none: Picked = new Map();

describe("что заказать", () => {
  const rows = [row("a"), row("b", { people: 5, units: 6 }), row("c", { openBatchId: 7 }), row("d", { stock: 2, variantName: "Белый" })];

  it("сначала то, чего ждут больше; фильтр и слова сужают вместе", () => {
    expect(wanted(rows, "ALL", "")[0]?.productId).toBe("b");
    expect(wanted(rows, "GOING", "").map((d) => d.productId)).toEqual(["c"]);
    expect(wanted(rows, "STOCK", "белый мышь").map((d) => d.productId)).toEqual(["d"]);
    expect(wanted(rows, "TODO", "нет такого")).toEqual([]);
    expect(wantedCount(rows, "TODO")).toBe(3);
  });

  it("выбранное начинается со спроса, количество можно поменять, второе нажатие снимает", () => {
    const b = rows[1]!;
    const one = togglePick(none, b);
    expect(chosen(rows, one)).toEqual([{ productId: "b", variantId: undefined, qty: 6 }]);
    expect(chosen(rows, setPick(one, b, 10))[0]?.qty).toBe(10);
    expect(chosen(rows, togglePick(one, b))).toEqual([]);
  });

  it("уже поехавшее и исчезнувшее в поставку не берём", () => {
    const picked = togglePick(togglePick(none, rows[0]!), rows[1]!);
    expect(chosen([row("a", { openBatchId: 9 })], picked)).toEqual([]);
  });
});
