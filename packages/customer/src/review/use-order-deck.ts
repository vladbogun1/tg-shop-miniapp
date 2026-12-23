"use client";

/** Состояние отзывов на заказ: черновик каждого товара, какой товар открыт, отправка всего готового разом. */
import { useState } from "react";
import { ApiError } from "@shop/core/errors";
import type { OrderReviewLine, OrderReviews } from "@shop/core/types";
import type { ReviewApi } from "./api";
import { isReady, isSaved, isStarted, nextToFill, toItem, type LineDraft } from "./order-draft";
import { usePhotoDrafts } from "./use-review-photos";

export interface OrderDeckOptions {
  api: Pick<ReviewApi, "uploadPhoto" | "submitOrder" | "orders">;
  order: OrderReviews;
  messages: { failed: string; photoFailed: string };
  onChanged: (order: OrderReviews) => void;
  onSent?: () => void;
}

type Written = Pick<LineDraft, "rating" | "text">;
const BLANK: Written = { rating: 0, text: "" };

export function useOrderDeck({ api, order, messages, onChanged, onSent }: OrderDeckOptions) {
  const [written, setWritten] = useState<Record<number, Written>>({});
  const [current, setCurrent] = useState(() => (order.lines.find((l) => !l.review) ?? order.lines[0]).orderItemId);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  /** Нажали «Отправить», а начатый отзыв не дописан: показан он, вторая кнопка отправляет без него. */
  const [confirming, setConfirming] = useState(false);
  const [sent, setSent] = useState(false);
  const drafts = usePhotoDrafts({ api, failedText: messages.photoFailed });

  const photosOf = (l: OrderReviewLine) => drafts.of(String(l.orderItemId), l.review?.photos.length ?? 0);
  // Отзыв мог появиться и с другого устройства: набранное здесь к нему уже не относится, добавить можно только фото.
  const draftOf = (l: OrderReviewLine): LineDraft => ({ ...((!l.review && written[l.orderItemId]) || BLANK), photos: photosOf(l).items });
  const ready = order.lines.filter((l) => isReady(l, draftOf(l)));
  const unfinished = order.lines.filter((l) => isStarted(draftOf(l)) && !isReady(l, draftOf(l)));
  const line = order.lines.find((l) => l.orderItemId === current) ?? order.lines[0];
  const next = nextToFill(order, draftOf, line.orderItemId);

  function open(orderItemId: number) {
    setCurrent(orderItemId);
    setConfirming(false);
  }

  function write(patch: Partial<Written>) {
    setSent(false);
    setWritten((all) => ({ ...all, [line.orderItemId]: { ...(all[line.orderItemId] ?? BLANK), ...patch } }));
  }

  /** Убирает черновики товаров, чей отзыв сервер уже принял. */
  function drop(accepted: OrderReviewLine[]) {
    accepted.forEach((l) => photosOf(l).clear());
    setWritten((all) => Object.fromEntries(Object.entries(all).filter(([id]) => !accepted.some((l) => String(l.orderItemId) === id))));
  }

  function accept(fresh: OrderReviews, accepted: OrderReviewLine[]) {
    drop(accepted);
    onChanged(fresh);
    setSent(true);
    const left = fresh.lines.find((l) => !l.review);
    if (left) setCurrent(left.orderItemId);
    onSent?.();
  }

  /** Ответ мог потеряться по дороге, а отзывы — уже сохраниться: сверяемся с сервером, прежде чем показать ошибку. */
  async function recover(e: unknown) {
    const text = e instanceof ApiError ? e.message : messages.failed;
    const fresh = (await api.orders(order.orderId).catch(() => []))[0];
    if (!fresh) return setErr(text);
    const accepted = ready.filter((l) => isSaved(l, draftOf(l), fresh.lines.find((f) => f.orderItemId === l.orderItemId)?.review));
    if (accepted.length === ready.length) return accept(fresh, accepted);
    drop(accepted);
    onChanged(fresh);
    setErr(text);
  }

  async function send() {
    if (ready.length === 0 || busy) return;
    if (unfinished.length > 0 && !confirming) {
      setCurrent(unfinished[0].orderItemId);
      setConfirming(true);
      return;
    }
    setBusy(true);
    setSent(false);
    setErr(null);
    setConfirming(false);
    try {
      accept(await api.submitOrder(order.orderId, ready.map((l) => toItem(l, draftOf(l)))), ready);
    } catch (e) {
      await recover(e);
    } finally {
      setBusy(false);
    }
  }

  return { line, next, ready, draftOf, photosOf, open, write, send, busy, err, sent, confirming: confirming && unfinished.length > 0 };
}

export type OrderDeck = ReturnType<typeof useOrderDeck>;
