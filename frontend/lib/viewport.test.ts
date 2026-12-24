import { describe, expect, it } from "vitest";
import { keyboardTakes } from "./viewport";

describe("keyboardTakes", () => {
  it("клавиатура открыта, когда при вводе видно заметно меньше обычного", () => {
    expect(keyboardTakes(844, 508, true)).toBe(true);
  });
  it("адресная строка браузера — не клавиатура", () => {
    expect(keyboardTakes(844, 750, true)).toBe(false);
  });
  it("клавиатуру убрали кнопкой «Назад», поле осталось в фокусе", () => {
    expect(keyboardTakes(844, 844, true)).toBe(false);
  });
  it("окно стало ниже само по себе, никто не печатает", () => {
    expect(keyboardTakes(844, 508, false)).toBe(false);
  });
});
