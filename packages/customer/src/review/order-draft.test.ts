import { describe, expect, it } from "vitest";
import type { BonusCode, MyReview, OrderReviewLine, OrderReviews } from "@shop/core/types";
import type { DraftPhoto } from "./draft-photos";
import { isReady, isSaved, mergeOrders, missingIn, nextToFill, previewBonus, toItem, withFinished, type LineDraft } from "./order-draft";

const EMPTY: LineDraft = { rating: 0, text: "", photos: [] };
const TEXT = "Отличная мышка, беру вторую";
const photo = (status: DraftPhoto["status"] = "ready"): DraftPhoto => ({
  id: "p",
  file: new File(["x"], "a.jpg"),
  preview: null,
  status,
  progress: 1,
  photo: status === "ready" ? { id: 7, key: "k" } : null,
});
const review = (over: Partial<MyReview> = {}) => ({ status: "PUBLISHED", photos: [], photoOffer: null, ...over }) as unknown as MyReview;
const line = (id: number, r: MyReview | null = null) => ({ orderItemId: id, productId: `p${id}`, title: `T${id}`, review: r }) as unknown as OrderReviewLine;
const STEPS = [
  { photoReviews: 0, offer: { percent: 2, maxDiscountMinor: 4_000 } },
  { photoReviews: 1, offer: { percent: 5, maxDiscountMinor: 10_000 } },
  { photoReviews: 2, offer: { percent: 5, maxDiscountMinor: 15_000 } },
  { photoReviews: 3, offer: { percent: 5, maxDiscountMinor: 20_000 } },
];
const order = (lines: OrderReviewLine[], bonus: Partial<OrderReviews["bonus"]> = {}): OrderReviews => ({
  orderId: "o",
  deliveredAt: null,
  lines,
  bonus: { code: null, steps: STEPS, reached: 0, ...bonus },
});
const drafts = (map: Record<number, Partial<LineDraft>>) => (l: OrderReviewLine): LineDraft => ({ ...EMPTY, ...map[l.orderItemId] });
const sum = (o: OrderReviews, map: Record<number, Partial<LineDraft>>) => previewBonus(o, drafts(map))?.offer?.maxDiscountMinor ?? 0;

describe("цифра на купоне меняется сразу", () => {
  const three = order([line(1), line(2), line(3)]);
  it("ничего — 0, звёзды без текста — 40, фото — 100, 150, 200", () => {
    expect(sum(three, {})).toBe(0);
    expect(sum(three, { 1: { rating: 5 } })).toBe(4_000);
    expect(sum(three, { 1: { rating: 5, photos: [photo("uploading")] } })).toBe(10_000);
    expect(sum(three, { 1: { photos: [photo()] }, 2: { photos: [photo()] } })).toBe(15_000);
    expect(sum(three, { 1: { photos: [photo()] }, 2: { photos: [photo()] }, 3: { photos: [photo()] } })).toBe(20_000);
  });
  it("два фото одного товара — это один товар; незагрузившееся фото не считается", () => {
    expect(sum(three, { 1: { photos: [photo(), photo()] } })).toBe(10_000);
    expect(sum(three, { 1: { rating: 4, photos: [photo("failed")] } })).toBe(4_000);
  });
  it("говорит, сколько товаров с фото до следующей ступени", () => {
    expect(previewBonus(three, drafts({ 1: { photos: [photo()] } }))).toMatchObject({ state: "draft", reached: 0, expected: 2, next: { photos: 1 } });
    expect(previewBonus(three, drafts({}))).toMatchObject({ state: "start", expected: 0 });
  });
});

describe("после отправки", () => {
  const code = { code: "THANKS", percent: 5, maxDiscountMinor: 10_000, state: "ACTIVE" } as BonusCode;
  it("показан промокод; новый товар с фото поднимает его, текст — нет", () => {
    const o = order([line(1, review({ photos: [{ id: 1, key: "k" }] })), line(2)], { code, reached: 2 });
    expect(previewBonus(o, drafts({}))).toMatchObject({ state: "yours", offer: code, expected: 2, next: { photos: 1 } });
    expect(previewBonus(o, drafts({ 2: { rating: 5 } }))).toMatchObject({ state: "yours", offer: code });
    expect(sum(o, { 2: { rating: 5, photos: [photo()] } })).toBe(15_000);
  });
  it("старый промокод больше первых ступеней: цифра не падает", () => {
    const o = order([line(1, review()), line(2)], { code, reached: 2 });
    expect(sum(o, { 2: { photos: [photo()] } })).toBe(10_000);
  });
  it("отзывы на проверке: скидка обещана, но ещё не выдана", () => {
    const o = order([line(1, review({ status: "PENDING", photos: [{ id: 1, key: "k" }] })), line(2)]);
    expect(previewBonus(o, drafts({}))).toMatchObject({ state: "moderation", reached: 0, expected: 2 });
  });
  it("промокод использован — обещать нечего", () => {
    expect(previewBonus(order([line(1)], { steps: [], code: { ...code, state: "USED" } }), drafts({}))).toBeNull();
  });
});

describe("что отправляется", () => {
  it("нужны оценка, текст и загруженные фото", () => {
    expect(missingIn(line(1), EMPTY)).toBe("both");
    expect(missingIn(line(1), { ...EMPTY, text: TEXT })).toBe("rating");
    expect(missingIn(line(1), { ...EMPTY, rating: 5 })).toBe("text");
    expect(missingIn(line(1), { rating: 5, text: TEXT, photos: [photo("uploading")] })).toBe("photoLoading");
    expect(missingIn(line(1), { rating: 5, text: TEXT, photos: [photo("uploading"), photo("failed")] })).toBe("photoFailed");
    expect(isReady(line(1), { rating: 5, text: TEXT, photos: [photo()] })).toBe(true);
  });
  it("к готовому отзыву уходят только фото, без оценки", () => {
    const done = line(1, review());
    expect(isReady(done, EMPTY)).toBe(false);
    expect(toItem(done, { ...EMPTY, photos: [photo()] })).toEqual({ orderItemId: 1, photoIds: [7] });
    expect(toItem(line(2), { rating: 4, text: ` ${TEXT} `, photos: [] })).toEqual({ orderItemId: 2, rating: 4, text: TEXT, photoIds: [] });
  });
  it("«дальше» идёт по кругу и пропускает готовые и отправленные", () => {
    const o = order([line(1), line(2, review()), line(3), line(4)]);
    const d = drafts({ 3: { rating: 5, text: TEXT } });
    expect(nextToFill(o, d, 1)?.orderItemId).toBe(4);
    expect(nextToFill(o, d, 4)?.orderItemId).toBe(1);
    expect(nextToFill(order([line(1)]), drafts({}), 1)).toBeNull();
  });
});

it("сохранённым считается только свой отзыв: тот же текст, оценка и все фото", () => {
  const d = { rating: 5, text: ` ${TEXT} `, photos: [photo()] };
  const saved = review({ rating: 5, text: TEXT, photos: [{ id: 1, key: "k" }] });
  expect(isSaved(line(1), d, saved)).toBe(true);
  expect(isSaved(line(1), d, null)).toBe(false);
  expect(isSaved(line(1), { ...d, text: "Совсем другой отзыв" }, saved)).toBe(false);
  expect(isSaved(line(1), d, review({ rating: 5, text: TEXT }))).toBe(false);
  expect(isSaved(line(1, saved), { ...EMPTY, photos: [photo()] }, saved)).toBe(false);
});

it("заказ, пропавший из общего списка, перечитывается, а законченный остаётся как есть", async () => {
  const open = order([line(1)]);
  const done = order([line(1, review())]);
  expect(await withFinished([], [open], async () => [done])).toEqual([done]);
  expect(await withFinished([open], [open], async () => { throw new Error("лишний запрос"); })).toEqual([open]);
  expect(await withFinished([], [done], async () => { throw new Error("лишний запрос"); })).toEqual([done]);
});

it("заказ, где всё оценено, остаётся на экране, а новый закрытый не появляется", () => {
  const open = order([line(1)]);
  const done = order([line(1, review())]);
  expect(mergeOrders([], [done])).toEqual([]);
  expect(mergeOrders([open], [done])).toEqual([done]);
  expect(mergeOrders([done], [])).toEqual([done]);
});
