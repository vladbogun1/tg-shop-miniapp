import { describe, expect, it } from "vitest";
import { nextCard, shelfState, undecided } from "./shelf";
import type { SupplyShelfCard } from "./types";

const card = (productId: string, change: Partial<SupplyShelfCard> = {}): SupplyShelfCard => ({ productId, active: false, archived: false, missing: [], plan: null, ...change }) as SupplyShelfCard;
const plan = (state: string) => ({ state, reason: null, by: null, at: "" }) as SupplyShelfCard["plan"];

describe("показ на сайте", () => {
  it("большая кнопка открывает карточку своего шага", () => {
    const cards = [card("ready"), card("empty", { missing: ["PHOTO"] })];
    expect(nextCard(cards, "PUBLISH")?.productId).toBe("ready");
    expect(nextCard(cards, "COMPLETE_CARDS")?.productId).toBe("empty");
  });

  it("решённое больше не предлагает", () => {
    expect(undecided(card("a", { plan: plan("KEEP_HIDDEN") }))).toBe(false);
    expect(undecided(card("a", { active: true }))).toBe(false);
    expect(undecided(card("a", { plan: plan("SHOWN") }))).toBe(true);
  });

  it("говорит, чего не хватает", () => {
    expect(shelfState(card("a", { missing: ["PRICE", "PHOTO"] }))).toEqual({ text: "Не хватает: цена, фото", ready: false });
    expect(shelfState(card("a", { active: true })).text).toBe("На сайте");
  });
});
