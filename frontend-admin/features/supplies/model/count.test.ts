import { describe, expect, it } from "vitest";
import { countCommand, counted, countPlace, countTarget, recounted, said } from "./count";

const row = { counted: 5, again: 6, damaged: 1, marked: { "12": 2, "7": 3 }, title: "Мышь; белая" };

describe("строка пересчёта", () => {
  it("значение такое же, какое складывает сервер", () => {
    expect(said(row)).toBe("5;6;1;7=3,12=2;Мышь; белая");
    expect(said({ counted: 3, again: null, damaged: 0, marked: {}, title: "" })).toBe("3;;0;;");
    expect(said(null)).toBe("");
  });

  it("читается обратно", () => {
    expect(counted(said(row))).toEqual(row);
    expect(counted("")).toBeNull();
    expect(counted("0;;0;;")).toMatchObject({ counted: 0, again: null });
  });

  it("новое число сбрасывает повторный пересчёт и лишние метки, брак — не больше числа", () => {
    expect(recounted(row, 0, "")).toMatchObject({ counted: 0, again: null, damaged: 0, marked: {} });
    expect(recounted(row, 9, "")).toMatchObject({ counted: 9, again: null, damaged: 1, marked: row.marked });
  });

  it("команда несёт всю строку и то, что видел человек", () => {
    expect(countCommand("a/b", said(row), "2;;0;;")).toEqual({ goods: "a/b", title: "Мышь; белая", counted: 5, again: 6, damaged: 1, marked: row.marked, expected: "2;;0;;" });
    expect(countCommand("a", "", "2;;0;;")).toMatchObject({ counted: null, expected: "2;;0;;" });
  });

  it("адрес строки", () => {
    expect(countPlace(countTarget("31", "a/b"))).toEqual({ box: "31", goods: "a/b" });
  });
});
