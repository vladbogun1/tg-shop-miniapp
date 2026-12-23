"use client";

/** The shared review deck dressed for the Mini App: its pictures, stars, formats and haptics. */
import { deckKit, type DeckKit } from "@shop/customer/review/deck-kit";
import { REVIEW_MAX_LENGTH, reviewsApi } from "@/features/reviews/api";
import { useI18n } from "@/i18n/context";
import { formatDate } from "@/lib/format";
import { Image, resolveImageSrc } from "@/lib/image";
import { money } from "@/lib/money";
import { haptic, hapticSuccess } from "@/platform/telegram";
import { CopyCode } from "./BonusCodeCard";
import { StarInput } from "./Stars";

export function useDeckKit(): DeckKit {
  const { t, locale } = useI18n();
  return deckKit(locale, {
    api: reviewsApi,
    t,
    money,
    date: formatDate,
    image: (src, alt) => <Image src={src} alt={alt} size={96} className="h-full w-full" />,
    photoSrc: resolveImageSrc,
    stars: ({ value, onChange, disabled }) => <StarInput value={value} onChange={onChange} disabled={disabled} />,
    copy: (code) => <CopyCode value={code} />,
    maxLength: REVIEW_MAX_LENGTH,
    tap: haptic,
    success: hapticSuccess,
  });
}
