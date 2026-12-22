"use client";

import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { useApiMutation } from "@shop/ui/mutation";
import { toast } from "@shop/ui/toast";
import { isAuthenticated } from "@/lib/session";
import { inboxKeys } from "@/features/inbox";
import { reviewsApi } from "./api";
import { reviewKeys } from "./keys";
import { publishedToast, REVIEWS_PAGE_SIZE } from "./model/filters";
import type { AdminReview, ReviewAction, ReviewListParams } from "./model/types";

/** Бейдж меню опрашивает раз в минуту (не пресет live: счётчик, а не очередь). */
const PENDING_POLL_MS = 60_000;

export function useReviewsList(params: ReviewListParams, enabled: boolean) {
  return useQuery({
    queryKey: reviewKeys.list(params),
    queryFn: () => reviewsApi.list({ ...params, size: REVIEWS_PAGE_SIZE }),
    enabled,
    placeholderData: keepPreviousData,
    refetchOnWindowFocus: true,
  });
}

/**
 * Бейдж меню «Отзывы»: все отзывы на модерации — то же число, что на вкладке «На модерации».
 * (Группа «Внимание», которой пользовались раньше, не считает отложенные и обрывается на 100.)
 * Лежит под тем же корнем ключа, что и список: обновление после «Опубликовать»/«Скрыть» трогает и его.
 */
export function useReviewsPending() {
  return useQuery({
    queryKey: reviewKeys.pendingCount(),
    queryFn: async () => (await reviewsApi.list({ status: "PENDING", page: 0, size: 1 })).pendingCount,
    refetchInterval: PENDING_POLL_MS,
    refetchOnWindowFocus: true,
    retry: false,
    enabled: isAuthenticated(),
  });
}

interface ReviewActionVars {
  review: AdminReview;
  action: ReviewAction;
  text?: string;
  photoId?: number;
}

function call({ review, action, text, photoId }: ReviewActionVars): Promise<unknown> {
  switch (action) {
    case "publish":
      return reviewsApi.publish(review.id);
    case "hide":
      return reviewsApi.hide(review.id);
    case "reply":
      return reviewsApi.reply(review.id, text ?? "");
    case "delete":
      return reviewsApi.remove(review.id);
    case "deletePhoto":
      return reviewsApi.removePhoto(review.id, photoId!);
  }
}

function successText({ review, action, text }: ReviewActionVars): string {
  switch (action) {
    case "publish":
      return publishedToast(!!review.orderId);
    case "hide":
      return "Отзыв скрыт с витрины";
    case "reply":
      return text ? "Ответ сохранён" : "Ответ убран";
    case "delete":
      return "Отзыв удалён";
    case "deletePhoto":
      return "Фото убрано";
  }
}

/** Действия модерации. После каждого обновляются список, бейдж меню и «Внимание». */
export function useReviewActions() {
  const m = useApiMutation({
    mutationFn: (v: ReviewActionVars) => call(v),
    invalidate: [reviewKeys.all(), inboxKeys.all()],
    success: (_d, v) => successText(v),
    errorFallback: "Ошибка",
  });
  const busy = m.isPending && m.variables ? { id: m.variables.review.id, action: m.variables.action } : null;
  /** true — действие прошло (редактор ответа тогда закрывается). */
  const run = (v: ReviewActionVars): Promise<boolean> => m.mutateAsync(v).then(() => true, () => false);
  /** «Ответить и опубликовать»: два запроса подряд (не атомарно) — сначала ответ, потом публикация. */
  const replyAndPublish = async (review: AdminReview, text: string): Promise<boolean> => {
    if (!(await run({ review, action: "reply", text }))) return false;
    const ok = await run({ review, action: "publish" });
    if (!ok) toast.error("Ответ сохранён, публикация не прошла — нажмите «Опубликовать» ещё раз");
    return ok;
  };
  return { busy, run, replyAndPublish };
}
