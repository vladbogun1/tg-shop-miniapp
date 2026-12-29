import { describe, expect, it } from "vitest";
import { EMPTY_FIX, fixBody, fixedText, fixProblem, pickedRow, shelfRows, stockAfter, type FixDraft } from "./shelf-fix";
import { product } from "./test-helpers";

const draft = (over: Partial<FixDraft>): FixDraft => ({ ...EMPTY_FIX, ...over });

describe("исправить остаток", () => {
  it("товар без вариантов — одна строка, она выбрана сама", () => {
    const rows = shelfRows(product({ stock: 5 }));
    expect(pickedRow(rows, EMPTY_FIX)).toEqual({ variantId: null, name: "Мышь", stock: 5 });
  });

  it("вариант выбирает человек", () => {
    const rows = shelfRows(product({ variants: [{ id: "a", name: "S", stock: 1 }, { id: "b", name: "L", stock: 4 }] }));
    expect(pickedRow(rows, EMPTY_FIX)).toBeNull();
    expect(fixProblem(null, EMPTY_FIX)).toBe("Выберите вариант");
    expect(pickedRow(rows, draft({ variantId: "b" }))?.stock).toBe(4);
  });

  it("нашли — прибавляет, остальное — снимает, меньше нуля нельзя", () => {
    const [row] = shelfRows(product({ stock: 5 }));
    expect(stockAfter(row, draft({ what: "FOUND", units: 2 }))).toBe(7);
    expect(stockAfter(row, draft({ what: "BROKEN", units: 2 }))).toBe(3);
    const tooMany = draft({ what: "MISSING", units: 6 });
    expect(stockAfter(row, tooMany)).toBeNull();
    expect(fixProblem(row, tooMany)).toBe("На полке записано только 5 шт.");
  });

  it("«Другое» без пояснения не сохранить", () => {
    const [row] = shelfRows(product());
    expect(fixProblem(row, draft({ what: "OTHER", units: 1, note: "  " }))).toBe("Напишите, что случилось");
    expect(fixProblem(row, draft({ what: "OTHER", units: 1, note: "упала" }))).toBeNull();
  });

  it("в запросе — что видел человек, пустое не шлём", () => {
    const [row] = shelfRows(product({ stock: 5 }));
    expect(fixBody(row, draft({ what: "FOUND", units: 1, note: " " }))).toEqual({ what: "FOUND", units: 1, expectedStock: 5 });
    const [size] = shelfRows(product({ variants: [{ id: "a", name: "S", stock: 1 }] }));
    expect(fixBody(size, draft({ what: "TAKEN", units: 1, note: " обзор " }))).toEqual({ variantId: "a", what: "TAKEN", units: 1, note: "обзор", expectedStock: 1 });
  });

  it("итог говорит и об отложенном ждущим", () => {
    expect(fixedText("Мышь", { stock: 3, promised: 0 })).toBe("«Мышь»: теперь 3 шт.");
    expect(fixedText("Мышь", { stock: 3, promised: 2 })).toContain("Из них 2 шт. отложено");
  });
});
