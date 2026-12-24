/** Надписи фото и бонуса отзыва из словаря приложения; ключи `reviews.photos.*` и `reviews.offer.*` общие. */
import { reviewBonusText } from "@shop/core/bonuses";
import type { LooseT } from "@shop/core/i18n";
import type { ReviewBonusOffers } from "@shop/core/types";
import type { BonusTiersTexts, PhotoPickerTexts, PhotoStripTexts } from "@shop/ui/review";
import { REVIEW_MAX_PHOTOS } from "./draft-photos";

type Money = (minor: number) => string;

export function photoPickerTexts(t: LooseT): PhotoPickerTexts {
  return {
    add: t("reviews.photos.add"),
    hint: t("reviews.photos.hint", { n: REVIEW_MAX_PHOTOS }),
    remove: t("reviews.photos.remove"),
    retry: t("reviews.photos.retry"),
    uploading: t("reviews.photos.uploading"),
  };
}

export function photoStripTexts(t: LooseT): PhotoStripTexts {
  return {
    photo: (n, total) => t("reviews.photos.nth", { n, total }),
    close: t("common.close"),
    prev: t("reviews.photos.prev"),
    next: t("reviews.photos.next"),
  };
}

/** Размер скидки; «(до 40 ₴)» не рвётся между строками, перенос возможен только перед скобкой. */
function discountText(offer: Parameters<typeof reviewBonusText>[0], t: LooseT, money: Money): string {
  const [percent, ...cap] = reviewBonusText(offer, t, money).split(" (");
  return cap.length ? `${percent} (${cap.join(" (").replace(/ /g, "\u00a0")}` : percent;
}

/** «С фото −5% (до 100 ₴)» и «Без фото −2% (до 40 ₴)»; null — за этот отзыв бонуса не будет (или сервер прежней версии о нём молчит). */
export function bonusTiersTexts(offers: ReviewBonusOffers | null | undefined, t: LooseT, money: Money): BonusTiersTexts | null {
  const { withPhoto, withoutPhoto } = offers ?? {};
  if (!withPhoto && !withoutPhoto) return null;
  return {
    title: t("reviews.offer.title"),
    withPhoto: withPhoto ? { label: t("reviews.offer.withPhoto"), value: discountText(withPhoto, t, money) } : null,
    withoutPhoto: withoutPhoto ? { label: t("reviews.offer.withoutPhoto"), value: discountText(withoutPhoto, t, money) } : null,
  };
}

/** Одной фразой: «За отзыв с фото — −5% (до 100 ₴) на следующий заказ, без фото — −2% (до 40 ₴)»; null — бонуса нет. */
export function bonusOffersPhrase(offers: ReviewBonusOffers | null | undefined, t: LooseT, money: Money): string | null {
  const withPhoto = offers?.withPhoto && discountText(offers.withPhoto, t, money);
  const without = offers?.withoutPhoto && discountText(offers.withoutPhoto, t, money);
  if (withPhoto && without) return t("reviews.offer.both", { photo: withPhoto, plain: without });
  if (withPhoto) return t("reviews.offer.photoOnly", { d: withPhoto });
  if (without) return t("reviews.offer.any", { d: without });
  return null;
}
