import { describe, expect, it } from "vitest";
import { costCommand, costLines, costOf, freightText, leftToSpread, newCost, otherCosts, profitNote, soldText, spentOf, termsOf, unitText } from "./costs";
import type { SupplyCostExpense, SupplyCostRow, SupplyCostView, SupplySalesView } from "./types";

const row = (lineId: string, units: number, weightG: number | null = null) => ({ lineId, title: `Товар ${lineId}`, variant: null, units, weightG }) as SupplyCostRow;
const rows = [row("1", 10), row("2", 6)];
const lines = costLines(rows, []);
const bill = (change: Partial<SupplyCostExpense> = {}) =>
  ({ id: "9", kind: "FREIGHT", amountMinor: 96_000, uahMinor: 96_000, currency: "UAH", rate: null, spentOn: null, note: null, method: "BY_QTY", used: "BY_QTY", lineIds: [], parts: {}, compensates: null, documentId: null, charge: false, files: [], ...change }) as SupplyCostExpense;
const view = (change: Partial<SupplyCostView>) => ({ freight: "UNKNOWN", expenses: [], purchaseMinor: 1_168_452, expensesMinor: 0, unreturnedMinor: 0, ...change }) as SupplyCostView;
const missing = (d: ReturnType<typeof newCost>) => {
  const t = termsOf(d, lines);
  return "missing" in t ? t.missing : null;
};

describe("счёт за доставку", () => {
  it("пока чего-то не хватает, говорит чего", () => {
    expect(missing(newCost("FREIGHT"))).toBe("Введите сумму счёта");
    expect(missing(newCost("FREIGHT", { amount: "960" }))).toMatch(/способ распределения/);
    expect(missing(newCost("FREIGHT", { amount: "120", currency: "USD", method: "BY_QTY" }))).toMatch(/курс/);
    expect(missing(newCost("OTHER", { amount: "50", back: true, method: "BY_QTY" }))).toMatch(/за что/);
  });

  it("сумма уходит в копейках, возврат — со знаком минус", () => {
    expect(termsOf(newCost("FREIGHT", { amount: "960,50", method: "BY_QTY" }), lines)).toMatchObject({ terms: { amountMinor: 96_050, currency: "UAH", method: "BY_QTY", parts: undefined } });
    expect(termsOf(newCost("OTHER", { amount: "50", back: true, note: "Скидка", method: "BY_QTY" }), lines)).toMatchObject({ terms: { amountMinor: -5_000 } });
  });

  it("ручные доли должны сойтись с суммой", () => {
    const d = newCost("FREIGHT", { amount: "100", method: "MANUAL", parts: { "1": "60" } });
    expect(leftToSpread(d, lines)).toBe(4_000);
    expect(missing(d)).toMatch(/Осталось разложить/);
    expect(missing({ ...d, parts: { "1": "60", "2": "x" } })).toMatch(/Проверьте/);
    expect(termsOf({ ...d, parts: { "1": "60", "2": "40" } }, lines)).toMatchObject({ terms: { parts: { "1": 6_000, "2": 4_000 } } });
  });

  it("по весу нужен вес каждой позиции", () => {
    const d = newCost("FREIGHT", { amount: "100", method: "BY_WEIGHT", parts: { "1": "80" } });
    expect(missing(d)).toMatch(/вес/);
    expect(termsOf({ ...d, parts: { "1": "80", "2": "1200" } }, lines)).toMatchObject({ terms: { parts: { "1": 80, "2": 1200 } } });
  });

  it("внесённый счёт открывается таким, каким его записали", () => {
    const d = costOf(bill({ amountMinor: 96_050, method: "MANUAL", parts: { "1": 90_000, "2": 6_050 } }), rows);
    expect(d).toMatchObject({ id: "9", amount: "960,50", parts: { "1": "900", "2": "60,50" } });
    const t = termsOf(d, lines);
    expect("terms" in t && costCommand(d, t.terms, { again: false, belowZero: false, reason: " " })).toMatchObject({ action: "CHANGE", expenseId: "9", reason: undefined, terms: { amountMinor: 96_050 } });
  });

  it("пришедшее вместо другого товара не удваивает строку", () => {
    expect(costLines([row("1", 2), row("1", 1), row("2", 1)], [])).toMatchObject([{ lineId: "1", units: 3 }, { lineId: "2", units: 1 }]);
    expect(costLines(rows, ["2"])).toHaveLength(1);
  });
});

describe("деньги поставки", () => {
  it("строка говорит, во сколько обошлась штука и что стало с пришедшими", () => {
    expect(unitText({ unitMinor: 117_042, average: false }).replace(/\s/g, " ")).toBe("Обошлась 1 170,42 ₴");
    expect(unitText({ unitMinor: 117_042, average: true })).toMatch(/^Обошлась в среднем/);
    expect(unitText({ unitMinor: null, average: false })).toBe("Закупка неизвестна");
    expect(unitText({ unitMinor: null, average: true })).toBe("Закупка известна не вся");
    expect(soldText({ sold: 0, reserved: 0, left: 2 })).toBeNull();
    expect(soldText({ sold: 1, reserved: 0, left: 1 })).toBe("Продано 1, осталось 1");
    expect(soldText({ sold: 1, reserved: 1, left: 0 })).toBe("Продано 1, ждёт оплаты 1, больше нет");
  });

  it("доставка — сумма счетов или почему её нет", () => {
    expect(freightText(view({ freight: "INCLUDED" }))).toEqual({ text: "Включена", waiting: false });
    expect(freightText(view({ freight: "WAITING" }))).toEqual({ text: "Ждём счёт", waiting: true });
    expect(freightText(view({ freight: "INVOICED", expenses: [bill()] }))).toMatchObject({ waiting: false });
    expect(freightText(view({ freight: "INVOICED", expenses: [bill({ uahMinor: null })] }))).toEqual({ text: "Нужен курс", waiting: true });
  });

  it("всего потрачено — закупка и расходы, остальное считается отдельно от доставки", () => {
    const v = view({ expenses: [bill()], expensesMinor: 100_000 });
    expect(spentOf(v)).toBe(1_268_452);
    expect(otherCosts(v)).toBe(4_000);
    expect(spentOf(view({ unreturnedMinor: 6_666 }))).toBe(1_175_118);
  });

  it("прибыль до закрытия расходов предварительная", () => {
    const sales = (change: Partial<SupplySalesView>) => ({ sold: 1, profitMinor: 1, preliminary: true, ...change }) as SupplySalesView;
    expect(profitNote(sales({}))).toBe("Предварительно");
    expect(profitNote(sales({ preliminary: false }))).toBe("Расходы учтены");
    expect(profitNote(sales({ sold: 0 }))).toBe("Продаж пока нет");
    expect(profitNote(sales({ profitMinor: null }))).toMatch(/закупка/);
  });
});
