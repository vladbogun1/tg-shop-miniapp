import type { OrderDetail } from "@shop/core/types";
import { describe, expect, it } from "vitest";
import { goneEntries, hasHistory, lineHistory, totalBefore } from "./item-history";

const entry = (kind: string, title: string) => ({ kind, title, quantity: 1 });
const order = (itemHistory: unknown, totalMinor = 9_650) => ({ totalMinor, items: [], itemHistory }) as unknown as OrderDetail;

const changed = order({
  groups: [
    { itemId: 7, entries: [entry("REPLACED", "Коврик")] },
    { itemId: null, entries: [entry("REMOVED", "Звуковая карта")] },
  ],
  initialTotalMinor: 10_150,
  returns: [{ itemId: 8, quantity: 1, at: "2026-12-24T12:00:00Z", refunded: true, newOrderId: null }],
  recentlyAddedIds: [],
});

describe("история состава у покупателя", () => {
  it("раскладывает ветки по строкам заказа", () => {
    expect(lineHistory(changed, 7).entries.map((e) => e.title)).toEqual(["Коврик"]);
    expect(lineHistory(changed, 8).returns).toHaveLength(1);
    expect(lineHistory(changed, 9)).toEqual({ entries: [], returns: [] });
    expect(goneEntries(changed).map((e) => e.title)).toEqual(["Звуковая карта"]);
  });

  it("сумма при оформлении видна, только если она стала другой", () => {
    expect(totalBefore(changed)).toBe(10_150);
    expect(totalBefore({ ...changed, totalMinor: 10_150 })).toBeNull();
  });

  it("заказ без изменений и ответ старого бэкенда без поля — истории нет", () => {
    for (const o of [order(null), order(undefined)]) {
      expect(hasHistory(o)).toBe(false);
      expect(goneEntries(o)).toEqual([]);
      expect(lineHistory(o, 7).entries).toEqual([]);
      expect(totalBefore(o)).toBeNull();
    }
    expect(hasHistory(changed)).toBe(true);
  });
});
