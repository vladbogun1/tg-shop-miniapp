"use client";

/** Поле фото в форме отзыва: миниатюры, добавление и ошибка загрузки. */
import type { LooseT } from "@shop/core/i18n";
import { PhotoPicker } from "@shop/ui/review";
import { photoPickerTexts } from "./texts";
import type { ReviewPhotosState } from "./use-review-photos";

export function ReviewPhotoField({
  photos,
  disabled,
  t,
}: {
  photos: ReviewPhotosState;
  disabled?: boolean;
  t: LooseT;
}) {
  return (
    <div className="flex flex-col gap-3 py-1">
      <PhotoPicker
        items={photos.items}
        room={photos.room}
        disabled={disabled}
        texts={photoPickerTexts(t)}
        onAdd={photos.add}
        onRemove={photos.remove}
        onRetry={photos.retry}
      />
      {photos.err && (
        <p role="alert" className="text-[12px] font-semibold text-[var(--danger)]">
          {photos.err}
        </p>
      )}
    </div>
  );
}
