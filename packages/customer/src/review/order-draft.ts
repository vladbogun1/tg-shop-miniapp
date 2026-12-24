/**
 * Отзывы на товары одного заказа до отправки: что начато, что готово и какой станет скидка. Без React.
 *
 * «Начато» и «готово» — разное. Цифра на купоне меняется от первого же действия (звезда, фото), а отправить можно
 * только дописанное; что именно не дописано — говорит `missingIn`.
 */
import type { MyReview, OrderReviewItem, OrderReviewLine, OrderReviews, ReviewBonusOffer } from "@shop/core/types";
import { allReady, readyIds, type DraftPhoto } from "./draft-photos";
import { REVIEW_MIN_LENGTH } from "./use-review-form";

export interface LineDraft {
  rating: number;
  text: string;
  photos: DraftPhoto[];
}

export type DraftOf = (line: OrderReviewLine) => LineDraft;

/** Чего не хватает, чтобы отправить отзыв о товаре. */
export type Missing = "both" | "rating" | "text" | "photoLoading" | "photoFailed";

export function isStarted(d: LineDraft): boolean {
  return d.rating > 0 || d.text.trim() !== "" || d.photos.length > 0;
}

/** null — можно отправлять. У товара с отзывом дописывать нечего: к нему только добавляют фото. */
export function missingIn(line: OrderReviewLine, d: LineDraft): Missing | null {
  if (!line.review) {
    const noText = [...d.text.trim()].length < REVIEW_MIN_LENGTH;
    if (d.rating < 1) return noText ? "both" : "rating";
    if (noText) return "text";
  }
  if (allReady(d.photos)) return null;
  return d.photos.some((p) => p.status === "failed") ? "photoFailed" : "photoLoading";
}

export function isReady(line: OrderReviewLine, d: LineDraft): boolean {
  return isStarted(d) && missingIn(line, d) === null;
}

export function toItem(line: OrderReviewLine, d: LineDraft): OrderReviewItem {
  const photoIds = readyIds(d.photos);
  return line.review ? { orderItemId: line.orderItemId, photoIds } : { orderItemId: line.orderItemId, rating: d.rating, text: d.text.trim(), photoIds };
}

/** Сервер сохранил именно этот черновик (а не чужой отзыв о том же товаре, отправленный с другого устройства). */
export function isSaved(line: OrderReviewLine, d: LineDraft, now: MyReview | null | undefined): boolean {
  if (!now || now.photos.length < (line.review?.photos.length ?? 0) + d.photos.length) return false;
  return !!line.review || (now.rating === d.rating && now.text === d.text.trim());
}

/** Осталось что оценить или есть отзыв, фото к которому ещё увеличит скидку. */
export function isOpenOrder(order: OrderReviews): boolean {
  return order.lines.some((l) => !l.review || !!l.review.photoOffer);
}

/** Куда перейти от `from`: следующий по кругу товар без отзыва, который ещё не готов к отправке. */
export function nextToFill(order: OrderReviews, draftOf: DraftOf, from: number): OrderReviewLine | null {
  const at = order.lines.findIndex((l) => l.orderItemId === from);
  const rest = [...order.lines.slice(at + 1), ...order.lines.slice(0, Math.max(0, at))];
  return rest.find((l) => !l.review && !isReady(l, draftOf(l))) ?? null;
}

/**
 * Общий список приходит без заказов, где делать больше нечего. Те, что мы помним открытыми, перечитываем поимённо:
 * иначе заказ, законченный в другом месте, так и остался бы на экране неоценённым. Уже законченные оставляем в данных
 * как есть: экран может не успеть отрисовать их до следующего ответа и показал бы вместо них прежнюю, пустую форму.
 */
export async function withFinished(fresh: OrderReviews[], known: OrderReviews[], load: (orderId: string) => Promise<OrderReviews[]>): Promise<OrderReviews[]> {
  const gone = known.filter((o) => !fresh.some((f) => f.orderId === o.orderId));
  return [...fresh, ...(await Promise.all(gone.map((o) => (isOpenOrder(o) ? load(o.orderId) : [o])))).flat()];
}

/** Заказы на экране: свежие данные вместо прежних; тот, где всё оценено, остаётся — на нём «спасибо» и промокод. */
export function mergeOrders(shown: OrderReviews[], fresh: OrderReviews[]): OrderReviews[] {
  const byId = new Map(fresh.map((o) => [o.orderId, o]));
  const known = new Set(shown.map((o) => o.orderId));
  return [...shown.map((o) => byId.get(o.orderId) ?? o), ...fresh.filter((o) => !known.has(o.orderId) && isOpenOrder(o))];
}

export interface BonusPreview {
  /** Какой станет скидка с тем, что заполнено; null — пока никакой. */
  offer: ReviewBonusOffer | null;
  /** Чья это цифра: ещё ничего, черновик, отзывы на проверке, выданный промокод. */
  state: "start" | "draft" | "moderation" | "yours";
  /** Сколько ступеней уже даёт промокод и сколько даст вместе с заполненным. */
  reached: number;
  expected: number;
  /** Следующая ступень и сколько ещё товаров нужно с фото; null — выше некуда. */
  next: { photos: number; offer: ReviewBonusOffer } | null;
  /** Есть ли уже хоть один товар с фото — от этого зависят слова о следующей ступени. */
  hasPhoto: boolean;
}

const hasOwnPhoto = (l: OrderReviewLine) => !!l.review && l.review.status !== "HIDDEN" && l.review.photos.length > 0;

/** null — отзывы о заказе ничего не меняют: бонус выключен, промокод использован или истёк. */
export function previewBonus(order: OrderReviews, draftOf: DraftOf): BonusPreview | null {
  const { code, steps, reached } = order.bonus;
  if (steps.length === 0) return null;
  const covered = (photos: number) => steps.filter((s) => s.photoReviews <= photos).length;

  const sentPhotos = order.lines.filter(hasOwnPhoto).length;
  const sentAny = order.lines.some((l) => l.review && l.review.status !== "HIDDEN");
  const sent = Math.max(reached, sentAny ? covered(sentPhotos) : 0);

  const started = order.lines.filter((l) => isStarted(draftOf(l)));
  const photos = sentPhotos + started.filter((l) => !hasOwnPhoto(l) && draftOf(l).photos.some((p) => p.status !== "failed")).length;
  const expected = Math.max(sent, started.length > 0 ? covered(photos) : 0);

  const above = steps[expected];
  return {
    offer: expected > reached ? steps[expected - 1].offer : code,
    state: expected > sent ? "draft" : sent > reached ? "moderation" : code ? "yours" : "start",
    reached,
    expected,
    next: above ? { photos: Math.max(1, above.photoReviews - photos), offer: above.offer } : null,
    hasPhoto: photos > 0,
  };
}
