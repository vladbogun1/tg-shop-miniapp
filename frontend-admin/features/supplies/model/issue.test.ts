import { describe, expect, it } from "vitest";
import { asksTerms, draftOf, goodsOfItem, limitsOf, missingIn, replaceable, resolutionOf, waysOf } from "./issue";
import type { SupplyPosition, SupplyPutAside, SupplyView } from "./types";

const line = (id: string, goods: string, qty: number, received = 0) =>
  ({ id, state: "ACTIVE", qty, received, replaced: 0, closed: 0, card: { value: goods, title: goods, variant: null, picture: null } }) as unknown as SupplyPosition;
const view = (lines: SupplyPosition[], finance = true) => ({ finance, orders: [{ positions: lines }] }) as unknown as SupplyView;
const item = (change: Partial<SupplyPutAside> = {}): SupplyPutAside => ({
  id: 3,
  goods: "white",
  title: "Мышь белая",
  variant: null,
  picture: null,
  kind: "OTHER",
  qty: 2,
  damaged: 0,
  again: null,
  counted: true,
  left: 2,
  leftDamaged: 0,
  decisions: [],
  ...change,
});
const actions = (v: SupplyView, i: SupplyPutAside) => waysOf(v, i, goodsOfItem(i)).map((w) => w.action);

describe("решения об отложенном", () => {
  it("вместо заказанного можно оставить, пока заказанного ждём", () => {
    expect(actions(view([line("7", "black", 1)]), item())).toEqual(["REPLACEMENT", "PAID", "SAMPLE", "WAIT_RIGHT", "RETURN", "ELSEWHERE"]);
    expect(actions(view([line("7", "black", 1, 1)]), item())).toEqual(["PAID", "SAMPLE", "RETURN", "ELSEWHERE"]);
  });

  it("без «Финансов» покупку не оформить", () => {
    expect(actions(view([line("7", "black", 1, 1)], false), item())).toEqual(["RETURN", "ELSEWHERE"]);
  });

  it("неизвестную вещь сначала находят в магазине", () => {
    expect(actions(view([line("7", "black", 1)]), item({ goods: "?1", kind: "UNKNOWN" }))).toEqual(["PICK", "WAIT_RIGHT", "RETURN", "ELSEWHERE"]);
  });

  it("брак нельзя оставить заменой, но по заказу он зачтётся", () => {
    const broken = item({ goods: "black", left: 0, leftDamaged: 1 });
    expect(actions(view([line("7", "black", 1), line("8", "red", 1)]), broken)).toEqual(["ORDERED", "WAIT_RIGHT", "RETURN", "ELSEWHERE"]);
  });
});

describe("что уходит на сервер", () => {
  const v = view([line("7", "black", 1)]);

  it("замены не больше, чем ждём; остальное остаётся отложенным", () => {
    const goods = goodsOfItem(item())!;
    const d = draftOf(v, item(), "REPLACEMENT", goods, replaceable(v, goods)[0]);
    expect(d.whole).toBe(1);
    expect(missingIn(d)).toBeNull();
    expect(resolutionOf("12", item(), d)).toEqual({ box: 12, item: 3, action: "REPLACEMENT", qty: 1, damaged: 0, lineId: 7 });
  });

  it("доплату и докупку объясняют", () => {
    const goods = goodsOfItem(item());
    const swap = { ...draftOf(v, item(), "REPLACEMENT", goods, v.orders[0].positions[0]), money: "12,5" };
    expect(missingIn(swap)).toBe("Напишите, откуда известна доплата");
    expect(resolutionOf("12", item(), { ...swap, note: " чек " })).toMatchObject({ extraMinor: 1250, note: "чек" });
    const paid = draftOf(v, item(), "PAID", goods, null);
    expect(missingIn(paid)).toBe("Впишите закупку за штуку");
    expect(missingIn({ ...paid, money: "0", note: "чек" })).toBe("Впишите закупку за штуку");
    expect(missingIn({ ...paid, money: "100", note: "чек" })).toBeNull();
  });

  it("возвращают целые и брак вместе, а карточку неизвестной вещи шлют только со складом", () => {
    const some = item({ goods: "?1", left: 1, leftDamaged: 1 });
    const d = draftOf(v, some, "RETURN", null, null);
    expect(resolutionOf("12", some, d)).toEqual({ box: 12, item: 3, action: "RETURN", qty: 2, damaged: 1 });
    const found = { value: "red", title: "Красная", variant: null, picture: null };
    expect(resolutionOf("12", some, draftOf(v, some, "SAMPLE", found, null)).goods).toBe("red");
  });

  it("по заказу — не больше ожидаемого", () => {
    const black = item({ goods: "black", left: 1, leftDamaged: 2 });
    expect(limitsOf(v, black, { action: "ORDERED", goods: goodsOfItem(black), line: null }).all).toBe(1);
    expect(draftOf(v, black, "ORDERED", goodsOfItem(black), null)).toMatchObject({ whole: 1, damaged: 0 });
  });

  it("одну целую замену оформляют без лишнего шага", () => {
    const one = item({ left: 1 });
    expect(asksTerms(draftOf(v, one, "REPLACEMENT", goodsOfItem(one), v.orders[0].positions[0]), one)).toBe(false);
    expect(asksTerms(draftOf(v, one, "RETURN", null, null), one)).toBe(true);
  });
});
