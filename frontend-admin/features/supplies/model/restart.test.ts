import { describe, expect, it } from "vitest";
import { restartText } from "./restart";

const state = { pictured: true, said: true, typed: 0, former: false };

describe("restartText", () => {
  it("объясняет, почему нельзя", () => {
    expect(restartText({ ...state, pictured: false }).refused).toContain("скрины");
    expect(restartText({ ...state, said: false }).refused).toContain("ничего не меняли");
    expect(restartText(null).refused).not.toBeNull();
    expect(restartText(state).refused).toBeNull();
  });

  it("предупреждает о вписанных товарах, только когда они есть", () => {
    expect(restartText({ ...state, typed: 2 }).message).toContain("2 вписанных товара");
    expect(restartText(state).message).not.toContain("вписан");
  });
});
