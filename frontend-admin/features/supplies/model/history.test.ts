import { describe, expect, it } from "vitest";
import { tell } from "./history";
import type { SupplyEntry } from "./types";

const plain = (text: string) => text.replace(/\s/g, " ");
const entry = (change: Partial<SupplyEntry>): SupplyEntry =>
  ({ id: "1", version: 1, type: "EDIT", by: "Админ", at: "2026-12-29T10:00:00Z", reason: null, note: null, said: [], added: [], removed: [], reversible: false, costs: null, correction: null, ...change }) as SupplyEntry;
const word = (field: string, was: string | null, becomes: string | null, hidden = false) => ({ scope: "line:1", field, was, becomes, hidden }) as SupplyEntry["said"][number];

describe("история поставки", () => {
  it("поздний счёт показывает сумму, единицы и изменение прибыли", () => {
    const costs = { action: "ADD", kind: "FREIGHT", amountMinor: 96_000, currency: "UAH", units: 16, sold: 1, profitBefore: 137_958, profitAfter: 131_958 } as SupplyEntry["costs"];
    const told = tell(entry({ type: "COSTS", costs }));
    expect(told.title).toBe("Добавлен расход");
    expect(told.lines.map(plain)).toEqual(["Международная доставка · 960 ₴", "Изменилась закупка у 16 шт.", "К этому дню продано 1 шт."]);
    expect(told.profit).toEqual({ before: 137_958, after: 131_958 });
  });

  it("незнакомое событие читается, а код не показан", () => {
    expect(tell(entry({ type: "SOMETHING_NEW", note: "RAW_CODE:1" }))).toEqual({ title: "Изменение в поставке", lines: [], profit: null });
  });

  it("правка показывает было и стало, скрытые деньги — только название поля", () => {
    expect(tell(entry({ said: [word("QTY", "2", "3")] })).lines).toEqual(["Количество: 2 → 3"]);
    expect(tell(entry({ said: [word("UNIT", null, null, true)] })).lines).toEqual(["Цена закупки"]);
    expect(tell(entry({ said: [word("UNIT", "12.50", null)] })).lines).toEqual(["Цена закупки: 12,5 → как прочитано".replace("12,5", "12,50")]);
  });

  it("ссылка на товар в тексте не появляется", () => {
    expect(tell(entry({ type: "ANSWER", said: [word("PRODUCT", null, "0b1c-uuid")] })).lines).toEqual(["Товар магазина"]);
  });

  it("исправление называет товар и единицы измерения своего вида", () => {
    const correction = (kind: string, was: string, became: string) => ({ kind, about: "Мышь", was, became, units: 2, sold: 0, profitBefore: null, profitAfter: null, sales: [] }) as unknown as SupplyEntry["correction"];
    expect(tell(entry({ type: "CORRECTION", correction: correction("PRICE", "10000", "12050") })).lines.map(plain)).toEqual(["Мышь", "100 ₴ → 120,50 ₴"]);
    expect(tell(entry({ type: "CORRECTION", correction: correction("SUPPLY", "41", "46") })).lines).toEqual(["Мышь", "№41 → №46"]);
  });

  it("коробка и показ на сайте берут подробности из пометки", () => {
    expect(tell(entry({ type: "BOX_POST", note: "2" })).title).toBe("Коробка зачислена №2");
    expect(tell(entry({ type: "SHELF", note: "KEEP_HIDDEN: Мышь: белая" })).lines).toEqual(["Оставлен скрытым: Мышь: белая"]);
  });
});
