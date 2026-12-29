import { describe, expect, it } from "vitest";
import { commonAsks, currentAsk, pairOf, pairsOf, split, wholeKey } from "./ledger";
import { plural, typedNumber } from "./format";
import type { SupplyAsk, SupplyOrder, SupplyPosition, SupplyShopCard, SupplyView } from "./types";

const card = (value: string, stock: number) => ({ value, stock, missing: [] }) as unknown as SupplyShopCard;

const line = (key: string, over: Partial<SupplyPosition> = {}) =>
  ({ id: key, key, state: "ACTIVE", link: "CHOSEN", qty: 2, received: 0, replaced: 0, closed: 0, proofs: {}, places: [], card: card("a", 5), ...over }) as unknown as SupplyPosition;

const ask = (id: string, scope: string, hidden = false) => ({ id, scope, hidden, reason: "r" }) as unknown as SupplyAsk;

const view = (positions: SupplyPosition[], questions: SupplyAsk[] = [], finance = true) =>
  ({
    orders: [{ id: "1", pictures: [{ fileId: "10" }, { fileId: "11" }], positions } as unknown as SupplyOrder],
    questions,
    cards: [{ key: "n", lines: [{ key: "l9" }] }],
    fields: {},
    finance,
  }) as unknown as SupplyView;

const proof = (status: string) => ({ status, rule: "", conflicts: [] }) as never;

describe("pairsOf", () => {
  it("называет состояние пары", () => {
    const states = pairsOf(
      view(
        [
          line("l1"),
          line("l2"),
          line("l3", { proofs: { PRODUCT: proof("BLOCKED") }, link: "OPEN" }),
          line("l4", { link: "OPEN", card: null }),
          line("l5", { proofs: { QTY: proof("UNCONFIRMED") } }),
          line("l9", { link: "NEW", card: null }),
          line("l7", { state: "SKIPPED" }),
        ],
        [ask("q", "l2")],
      ),
    );
    expect(states.map((p) => p.state)).toEqual(["same", "asked", "aside", "choose", "look", "fresh", "off"]);
    expect(states[5].fresh?.key).toBe("n");
    expect(split(states).todo.map((p) => p.no)).toEqual([2, 3, 4, 5]);
  });

  it("цену без «Финансов» сверить нельзя, количество — можно", () => {
    const only = (field: string) => pairsOf(view([line("l1", { proofs: { [field]: proof("UNCONFIRMED") } })], [], false))[0].state;
    expect(only("UNIT")).toBe("finance");
    expect(only("QTY")).toBe("look");
  });

  it("остаток после прихода считает все строки этой карточки, кроме уже полученного", () => {
    const [first, second] = pairsOf(view([line("l1", { received: 1 }), line("l2", { qty: 4 })]));
    expect(first.stock).toEqual({ now: 5, after: 10 });
    expect(second.stock).toEqual({ now: 5, after: 10 });
  });

  it("вместо заменённых штук этот товар уже не ждём", () => {
    expect(pairsOf(view([line("l1", { qty: 2, received: 1, replaced: 1 })]))[0].stock).toEqual({ now: 5, after: 5 });
  });

  it("разделённую строку показывают части, вопрос по целой виден у каждой", () => {
    const pairs = pairsOf(view([line("l1", { state: "SPLIT" }), line("l1/1"), line("l1/2")], [ask("q", "l1")]));
    expect(pairs.map((p) => p.position.key)).toEqual(["l1/1", "l1/2"]);
    expect(pairs.every((p) => p.state === "asked")).toBe(true);
    expect(pairOf(pairs, ask("q", "l1"))?.position.key).toBe("l1/1");
    expect(wholeKey("l1/2")).toBe("l1");
  });

  it("номер скрина — по порядку в поставке", () => {
    const place = [{ documentId: "1", fileId: "11", left: 0, top: 0, right: 1, bottom: 1 }];
    expect(pairsOf(view([line("l1", { places: place }), line("l2")])).map((p) => p.picture)).toEqual([2, null]);
  });
});

describe("вопросы", () => {
  it("общие — те, что не про строку", () => {
    const v = view([line("l1")], [ask("a", "l1"), ask("b", "supply")]);
    expect(commonAsks(v, pairsOf(v)).map((q) => q.id)).toEqual(["b"]);
  });

  it("после ответа берётся следующий, на который можно ответить", () => {
    const asks = [ask("a", "l1", true), ask("b", "l2")];
    expect(currentAsk(asks, "a")?.id).toBe("a");
    expect(currentAsk(asks, "gone")?.id).toBe("b");
    expect(currentAsk([], null)).toBeNull();
  });
});

it("слова и числа", () => {
  expect([1, 2, 5, 11, 21, 112].map((n) => plural(n, "a", "b", "c"))).toEqual(["a", "b", "c", "c", "a", "c"]);
  expect([typedNumber("12.50"), typedNumber("12.00")]).toEqual(["12,50", "12"]);
});
