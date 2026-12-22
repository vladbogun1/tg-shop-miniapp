"use client";

/** «Добавить фото» к своему отзыву, в том числе уже опубликованному; говорит, какой станет скидка. */
import type { LooseT } from "@shop/core/i18n";
import { reviewBonusText } from "@shop/core/bonuses";
import type { MyReview, SubmitReviewResult } from "@shop/core/types";
import { Button } from "@shop/ui/primitives";
import type { ReviewApi } from "./api";
import { ReviewPhotoField } from "./ReviewPhotoField";
import { useAddPhotos } from "./use-add-photos";

export function AddPhotos({
  api,
  review,
  t,
  money,
  onDone,
}: {
  api: Pick<ReviewApi, "uploadPhoto" | "addPhotos">;
  review: MyReview;
  t: LooseT;
  money: (minor: number) => string;
  onDone: (result: SubmitReviewResult) => void;
}) {
  const { photos, busy, err, canSend, send } = useAddPhotos({ api, review, failedText: t("reviews.photos.failed"), onDone });
  return (
    <div className="flex flex-col gap-2">
      {review.photoOffer && (
        <p className="text-[13px] font-semibold text-[var(--accent-hi)]">
          {t("reviews.offer.addPhoto", { d: reviewBonusText(review.photoOffer, t, money) })}
        </p>
      )}
      <ReviewPhotoField photos={photos} disabled={busy} t={t} money={money} />
      {err && (
        <p role="alert" className="text-[12px] font-semibold text-[var(--danger)]">
          {err}
        </p>
      )}
      {photos.items.length > 0 && (
        <Button variant="accent" size="sm" className="self-start" loading={busy} disabled={!canSend} onClick={() => void send()}>
          {t("reviews.photos.send")}
        </Button>
      )}
    </div>
  );
}
