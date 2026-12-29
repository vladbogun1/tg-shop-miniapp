import { describe, expect, it } from "vitest";
import type { Pair } from "./ledger";
import { fitsWith, leavesNothing, lineSteps, movedLines, orderMoves, partsOf, preorderText, shipmentDraft, shipmentOf, termMissing, termText } from "./order";
import type { SupplyCard, SupplyPosition, SupplyView } from "./types";

const line = (id: string, over: Partial<SupplyPosition> = {}) => ({ id, key: id, state: "ACTIVE", qty: 2, received: 0, replaced: 0, closed: 0, cameFrom: null, wentTo: null, ...over }) as unknown as SupplyPosition;
const view = (positions: SupplyPosition[], over: Partial<SupplyView> = {}) =>
  ({ id: "1", phase: "FIXED", mayEdit: true, finance: true, deleted: false, boxes: [], orders: [{ id: "1", state: "FIXED", positions }], ...over }) as unknown as SupplyView;
const pair = (position: SupplyPosition) => ({ position }) as unknown as Pair;
const steps = (v: SupplyView) => orderMoves(v).map((m) => m.step);
const refused = (v: SupplyView, step: string) => orderMoves(v).find((m) => m.step === step)?.refused;

describe("действия с заказом", () => {
  it("пока ничего не пришло, можно всё", () => {
    const v = view([line("1"), line("2")]);
    expect(steps(v)).toEqual(["TERM", "PREORDER", "MOVE", "MERGE", "REOPEN", "COPY", "CANCEL"]);
    expect(orderMoves(v).every((m) => m.refused === null)).toBe(true);
    expect(orderMoves(v).at(-1)?.label).toBe("Отменить поставку");
  });

  it("после первого прихода отменяют только остальное", () => {
    const v = view([line("1", { received: 1 }), line("2")], { phase: "PARTIAL" });
    expect(steps(v)).toEqual(["TERM", "PREORDER", "MOVE", "COPY", "CANCEL"]);
    expect(orderMoves(v).at(-1)?.label).toBe("Остальное не приедет");
  });

  it("недоступное названо с причиной", () => {
    expect(refused(view([line("1")]), "MOVE")).toContain("одна строка");
    expect(refused(view([line("1"), line("2")], { boxes: [{ state: "COUNTING" }] as never }), "CANCEL")).toContain("пересчёт");
    const old = view([], { orders: [{ id: "1", state: "LEGACY", positions: [line("1"), line("2")] }] as never });
    expect(refused(old, "REOPEN")).toContain("старом разделе");
    expect(refused(old, "CANCEL")).toBeNull();
  });

  it("чужая поставка: срок и предзаказ — любому, состав — нет; объединение — «Финансы»", () => {
    expect(steps(view([line("1")], { mayEdit: false }))).toEqual(["TERM", "PREORDER", "COPY"]);
    expect(steps(view([line("1")], { finance: false }))).not.toContain("MERGE");
    expect(steps(view([line("1")], { phase: "RECEIVED" }))).toEqual(["COPY"]);
    expect(steps(view([line("1")], { phase: "CANCELLED", mayEdit: false }))).toEqual(["COPY"]);
    expect(steps(view([line("1")], { deleted: true }))).toEqual([]);
  });

  it("в черновике переносят только целый заказ, когда их несколько", () => {
    const order = (id: string) => ({ id, state: "REVIEW", positions: [line(id)] });
    expect(refused(view([line("1")], { phase: "REVIEW" }), "MOVE")).toContain("один заказ");
    const two = view([], { phase: "REVIEW", orders: [order("1"), order("2")] as never });
    expect(steps(two)).toEqual(["MOVE", "MERGE", "COPY"]);
    expect(refused(two, "MOVE")).toBeNull();
  });
});

describe("действия со строкой", () => {
  it("нетронутую делят, переносят или перестают ждать", () => {
    const v = view([line("1"), line("2", { qty: 1 })]);
    expect(lineSteps(v, pair(line("1")))).toEqual(["SPLIT", "MOVE", "CANCEL"]);
    expect(lineSteps(v, pair(line("2", { qty: 1 })))).toEqual(["MOVE", "CANCEL"]);
    expect(lineSteps(v, pair(line("3", { cameFrom: "7", key: "l1/1" })))).toEqual(["SPLIT", "TAKE_BACK", "MOVE", "CANCEL"]);
  });

  it("часть собирают, частично полученную только закрывают", () => {
    const v = view([line("1"), line("2")]);
    expect(lineSteps(v, pair(line("1", { key: "l1/2", qty: 1 })))).toEqual(["JOIN", "MOVE", "CANCEL"]);
    expect(lineSteps(v, pair(line("1", { received: 1 })))).toEqual(["CANCEL"]);
    expect(lineSteps(v, pair(line("1", { received: 2 })))).toEqual([]);
    expect(lineSteps(view([line("1")], { phase: "REVIEW" }), pair(line("1")))).toEqual(["SPLIT"]);
  });
});

it("все ожидаемые строки унести нельзя, из частично полученной — можно", () => {
  const lines = [line("1"), line("2")];
  expect(leavesNothing(view(lines), 1)).toBe(false);
  expect(leavesNothing(view(lines), 2)).toBe(true);
  expect(leavesNothing(view(lines, { phase: "PARTIAL" }), 2)).toBe(false);
});

it("объединяются и принимают строки только поставки той же стадии без прихода", () => {
  const other = (over: object) => ({ id: "2", deleted: false, phase: "FIXED", sums: { received: 0 }, ...over }) as unknown as SupplyCard;
  expect(fitsWith(view([]), other({}))).toBe(true);
  expect(fitsWith(view([]), other({ id: "1" }))).toBe(false);
  expect(fitsWith(view([]), other({ sums: { received: 1 } }))).toBe(false);
  expect(fitsWith(view([], { phase: "REVIEW" }), other({}))).toBe(false);
  expect(fitsWith(view([], { phase: "REVIEW" }), other({ phase: "REVIEW" }))).toBe(true);
});

it("части всегда складываются в строку", () => {
  expect(partsOf(5, [1, 2])).toEqual([2, 1, 2]);
  expect(partsOf(2, [2])).toBeNull();
  expect(partsOf(2, [])).toBeNull();
});

it("переезды сгруппированы по поставкам", () => {
  const v = view([line("1", { state: "SPLIT", wentTo: "9" }), line("2", { cameFrom: "7" }), line("3", { cameFrom: "7", qty: 1 }), line("4")]);
  const { away, here } = movedLines(v);
  expect(away.map((m) => [m.supply, m.lines])).toEqual([["9", ["1"]]]);
  expect(here).toEqual([{ supply: "7", lines: ["2", "3"], text: "2 позиции, 3\u00a0шт." }]);
});

describe("срок", () => {
  it("лишние для выбранного вида дни не отправляются", () => {
    const d = { ...shipmentDraft(null), from: "2027-01-10", to: "2027-01-20", carrier: "  " };
    expect(shipmentOf({ ...d, eta: "DATE" })).toMatchObject({ from: "2027-01-10", to: null, carrier: null, way: null });
    expect(shipmentOf({ ...d, eta: "APPROX" })).toMatchObject({ from: null, to: "2027-01-20" });
    expect(shipmentOf({ ...d, eta: "HIDDEN" })).toMatchObject({ from: null, to: null });
  });

  it("без нужного дня сохранить нельзя", () => {
    const d = shipmentDraft(null);
    expect(termMissing(d)).toBeNull();
    expect(termMissing({ ...d, eta: "DATE" })).toBe("Укажите день");
    expect(termMissing({ ...d, eta: "RANGE", from: "2027-01-10", to: "2027-01-09" })).toBe("Второй день раньше первого");
  });

  it("подписан так, как его увидят", () => {
    expect(termText(null)).toBe("Срок не указан");
    expect(termText({ eta: "APPROX", to: "2027-01-20" } as never)).toMatch(/^Примерно 20/);
  });
});

it("предзаказ словами", () => {
  const terms = { enabled: true, distribution: "QUEUE_HOLD", holdHours: 24 } as const;
  expect(preorderText(terms)).toBe("Включён · бронь на 24\u00a0ч");
  expect(preorderText({ ...terms, distribution: "ALL_AT_ONCE" })).toBe("Включён · сообщим всем сразу");
  expect(preorderText({ ...terms, enabled: false })).toBe("Выключен");
});
