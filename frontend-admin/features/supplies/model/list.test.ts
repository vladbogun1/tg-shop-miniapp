import { describe, expect, it } from "vitest";
import { sections, stateOf } from "./list";
import type { SupplyCard, SupplyPage } from "./types";

const card = (over: Partial<SupplyCard> & { id: string }) =>
  ({
    phase: "FIXED",
    transport: "IN_TRANSIT",
    nextAction: "RECEIVE",
    asks: null,
    questions: 0,
    deleted: false,
    shipment: null,
    costs: null,
    sums: { lines: 1, units: 10, received: 4, costUahMinor: null },
    createdAt: "2026-12-20T10:00:00Z",
    ...over,
  }) as SupplyCard;
const page = (items: SupplyCard[], waiting: SupplyCard[] = []): SupplyPage => ({ items, waiting, next: null, tabs: null });

describe("список поставок", () => {
  it("дело важнее этапа, удаление важнее всего", () => {
    const asks = { kind: "PUT_ASIDE", count: 2, since: null, overdue: false } as SupplyCard["asks"];
    expect(stateOf(card({ id: "1", asks })).note).toBe("Отложено 2\u00a0шт.");
    expect(stateOf(card({ id: "1", asks, deleted: true })).text).toBe("Удалена");
    expect(stateOf(card({ id: "1", phase: "PARTIAL" })).note).toBe("Зачислено 4 из 10");
  });

  it("«сверка готова» только когда сервер разрешил фиксировать", () => {
    expect(stateOf(card({ id: "1", phase: "REVIEW", nextAction: "FIX" })).text).toBe("Сверка готова");
    expect(stateOf(card({ id: "1", phase: "REVIEW", nextAction: "LOOK" })).text).toBe("Нужна сверка");
    expect(stateOf(card({ id: "1", phase: "REVIEW", nextAction: "ANSWER", questions: 3 })).text).toBe("3 вопроса");
  });

  it("ждущая поставка не повторяется в месяце, приехавшая дважды — тоже", () => {
    const [a, b, c] = [card({ id: "3" }), card({ id: "2" }), card({ id: "1", createdAt: "2026-11-05T10:00:00Z" })];
    const got = sections([page([a, b], [a]), page([b, c])]);
    expect(got.map((s) => [s.title, s.items.map((x) => x.id)])).toEqual([
      ["Нужно ваше действие", ["3"]],
      ["Декабрь 2026", ["2"]],
      ["Ноябрь 2026", ["1"]],
    ]);
  });
});
