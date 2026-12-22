"use client";

/** «Добавить фото» к своему уже отправленному отзыву: те же загрузки, что в форме, плюс отправка в отзыв. */
import { useState } from "react";
import { ApiError } from "@shop/core/errors";
import type { MyReview, SubmitReviewResult } from "@shop/core/types";
import type { ReviewApi } from "./api";
import { useReviewPhotos } from "./use-review-photos";

export interface AddPhotosOptions {
  api: Pick<ReviewApi, "uploadPhoto" | "addPhotos">;
  review: Pick<MyReview, "id" | "photos">;
  failedText: string;
  onDone: (result: SubmitReviewResult) => void;
}

export function useAddPhotos({ api, review, failedText, onDone }: AddPhotosOptions) {
  const photos = useReviewPhotos({ api, taken: review.photos.length, failedText });
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const canSend = photos.ids.length > 0 && photos.ready && !busy;

  async function send() {
    if (!canSend) return;
    setBusy(true);
    setErr(null);
    try {
      const result = await api.addPhotos(review.id, photos.ids);
      photos.clear();
      onDone(result);
    } catch (e) {
      setErr(e instanceof ApiError ? e.message : failedText);
    } finally {
      setBusy(false);
    }
  }

  return { photos, busy, err, canSend, send };
}
