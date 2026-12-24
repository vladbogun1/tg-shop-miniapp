import { describe, expect, it } from "vitest";
import { nextOpenKey, OPEN_KEY_INITIAL, type OpenKeyState } from "./open-key";

const play = (flags: boolean[]) => flags.reduce<OpenKeyState>(nextOpenKey, OPEN_KEY_INITIAL);

describe("nextOpenKey", () => {
  it("закрыто — номер 0; первое открытие — 1", () => {
    expect(play([false, false]).session).toBe(0);
    expect(play([false, true]).session).toBe(1);
  });

  it("пока открыто, номер не меняется (слой не пересоздаётся); каждое новое открытие — следующий номер", () => {
    expect(play([true, true, true]).session).toBe(1);
    expect(play([true, false, true]).session).toBe(2);
    expect(play([true, false, true, true, false, true]).session).toBe(3);
  });

  it("повтор того же значения возвращает тот же объект — состояние не перезаписывается", () => {
    const s = play([true]);
    expect(nextOpenKey(s, true)).toBe(s);
  });

  it("прерванный рендер ничего не портит: функция не хранит состояния, повторный расчёт даёт тот же ответ", () => {
    const before = play([true, false]);
    const discarded = nextOpenKey(before, true); // a render that React threw away
    expect(discarded.session).toBe(2);
    expect(nextOpenKey(before, true)).toEqual(discarded); // the next attempt starts from the committed state and agrees
    expect(before.session).toBe(1);
  });
});
