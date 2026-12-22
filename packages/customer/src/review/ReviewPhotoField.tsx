"use client";

/** Поле фото в форме отзыва: миниатюры, ошибка загрузки и сколько дадут с фото и без. */
import type { LooseT } from "@shop/core/i18n";
import type { ReviewBonusOffers } from "@shop/core/types";
import { BonusTiers, PhotoPicker } from "@shop/ui/review";
import { bonusTiersTexts, photoPickerTexts } from "./texts";
import type { ReviewPhotosState } from "./use-review-photos";

export function ReviewPhotoField({
  photos,
  offers,
  taken = 0,
  disabled,
  t,
  money,
}: {
  photos: ReviewPhotosState;
  /** Бонус за этот отзыв; без него (правка, бонус уже получен) размеры не показываются. */
  offers?: ReviewBonusOffers | null;
  /** Сколько фото у отзыва уже есть. */
  taken?: number;
  disabled?: boolean;
  t: LooseT;
  money: (minor: number) => string;
}) {
  const tiers = offers ? bonusTiersTexts(offers, t, money) : null;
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
      {tiers && <BonusTiers texts={tiers} hasPhoto={taken > 0 || photos.items.length > 0} />}
    </div>
  );
}
