"use client";

/**
 * Compact form of one review (1–5 stars + text + photos): editing my review while it is still PENDING.
 * New reviews are written in the order's deck (`@shop/customer/review/deck`).
 */
import { useQueryClient } from "@tanstack/react-query";
import { useReviewForm, type ReviewFormPolicy } from "@shop/customer/review/use-review-form";
import { ReviewPhotoField } from "@shop/customer/review/photos";
import { useReviewPhotos } from "@shop/customer/review/use-review-photos";
import { Button } from "@shop/ui/primitives";
import { useT } from "@/i18n/context";
import { REVIEW_MAX_LENGTH, REVIEW_MIN_LENGTH, reviewKeys, reviewsApi, type SubmitReviewResult } from "@/features/reviews/api";
import { haptic, hapticSuccess } from "@/platform/telegram";
import { StarInput } from "@/features/reviews/ui/Stars";

/** The Mini App: «Send» stays disabled until stars + enough text are in; the text is clamped while typing. */
const REVIEW_FORM_POLICY: ReviewFormPolicy = { maxLength: REVIEW_MAX_LENGTH, countCharacters: false, gateSubmit: true, clampInput: true };

/** After a review or its photos were sent: a haptic tick and fresh lists. */
export function useRefreshReviews(productId?: string) {
  const queryClient = useQueryClient();
  return (res: SubmitReviewResult) => {
    hapticSuccess();
    void queryClient.invalidateQueries({ queryKey: reviewKeys.allMine });
    void queryClient.invalidateQueries({ queryKey: reviewKeys.bonuses });
    const pid = productId ?? res.review.productId;
    if (pid) void queryClient.invalidateQueries({ queryKey: reviewKeys.product(pid) });
  };
}

export function ReviewForm({
  orderItemId,
  productId,
  initialRating = 0,
  initialText = "",
  photoCount = 0,
  submitLabel,
  onDone,
  onCancel,
}: {
  orderItemId: number;
  productId?: string;
  initialRating?: number;
  initialText?: string;
  /** Photos the review already has (editing). */
  photoCount?: number;
  submitLabel?: string;
  onDone: (result: SubmitReviewResult) => void;
  onCancel?: () => void;
}) {
  const t = useT();
  const refresh = useRefreshReviews(productId);
  const photos = useReviewPhotos({ api: reviewsApi, taken: photoCount, failedText: t("reviews.photos.failed") });
  const { rating, setRating, text, setText, busy, err, len, tooShort, canSubmit, submit } = useReviewForm({
    api: reviewsApi,
    orderItemId,
    initialRating,
    initialText,
    policy: REVIEW_FORM_POLICY,
    photos,
    messages: { ratingRequired: "", failed: t("reviews.form.failed") },
    onStart: haptic,
    onDone: (res) => {
      refresh(res);
      onDone(res);
    },
  });

  const fieldId = `review-text-${orderItemId}`;
  return (
    <div className="flex flex-col gap-2">
      <StarInput value={rating} onChange={setRating} disabled={busy} />
      <label htmlFor={fieldId} className="sr-only">
        {t("reviews.form.textLabel")}
      </label>
      <textarea
        id={fieldId}
        value={text}
        onChange={(e) => setText(e.target.value)}
        placeholder={t("reviews.form.placeholder")}
        rows={3}
        maxLength={REVIEW_MAX_LENGTH}
        disabled={busy}
        className="w-full resize-none rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] px-3 py-2.5 text-[14px] text-[var(--ink)] outline-none placeholder:text-[var(--faint)] focus:border-[var(--accent)] focus:shadow-[0_0_0_3px_var(--accent-soft)]"
      />
      <div className="flex items-center justify-between gap-3 px-0.5 text-[11px]">
        <span className={tooShort && len > 0 ? "text-[var(--warn)]" : "text-[var(--faint)]"}>
          {tooShort ? t("reviews.form.minHint", { n: REVIEW_MIN_LENGTH }) : rating < 1 ? t("reviews.form.pickStars") : ""}
        </span>
        <span className="tabular-nums text-[var(--faint)]" aria-live="polite">
          {text.length}/{REVIEW_MAX_LENGTH}
        </span>
      </div>
      <ReviewPhotoField photos={photos} disabled={busy} t={t} />
      {err && (
        <p role="alert" className="text-[12px] font-bold text-[var(--danger)]">
          {err}
        </p>
      )}
      <div className="flex gap-2">
        {onCancel && (
          <Button size="sm" className="flex-1" onClick={onCancel} disabled={busy}>
            {t("common.cancel")}
          </Button>
        )}
        <Button
          variant="accent"
          size="sm"
          className="flex-1"
          fullWidth={!onCancel}
          loading={busy}
          disabled={!canSubmit}
          onClick={submit}
        >
          {submitLabel ?? t("reviews.form.submit")}
        </Button>
      </div>
    </div>
  );
}
