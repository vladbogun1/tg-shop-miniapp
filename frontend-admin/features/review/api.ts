import { apiDelete, apiGet, apiPost } from "@/lib/http";
import { REVIEWS_PAGE_SIZE } from "./model/filters";
import type { AdminReview, AdminReviewPage, ReviewListParams } from "./model/types";

function qs(p: ReviewListParams): string {
  const sp = new URLSearchParams();
  sp.set("status", p.status);
  if (p.productId) sp.set("productId", p.productId);
  if (p.q?.trim()) sp.set("q", p.q.trim());
  for (const r of p.ratings ?? []) sp.append("ratings", String(r));
  if (p.unanswered) sp.set("unanswered", "true");
  if (p.withPhotos) sp.set("withPhotos", "true");
  sp.set("page", String(p.page));
  sp.set("size", String(p.size ?? REVIEWS_PAGE_SIZE));
  return sp.toString();
}

export const reviewsApi = {
  list: (p: ReviewListParams) => apiGet<AdminReviewPage>(`/api/admin/reviews?${qs(p)}`),
  /** Первый опубликованный отзыв заказа может выдать покупателю бонусный промокод (решает сервер). */
  publish: (id: number) => apiPost<AdminReview>(`/api/admin/reviews/${id}/publish`),
  hide: (id: number) => apiPost<AdminReview>(`/api/admin/reviews/${id}/hide`),
  /** Пустой текст убирает ответ. */
  reply: (id: number, text: string) => apiPost<AdminReview>(`/api/admin/reviews/${id}/reply`, { text }),
  removePhoto: (id: number, photoId: number) => apiDelete<AdminReview>(`/api/admin/reviews/${id}/photos/${photoId}`),
  remove: (id: number) => apiDelete<void>(`/api/admin/reviews/${id}`),
};
