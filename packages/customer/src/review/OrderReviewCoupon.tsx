"use client";

/** Купон заказа и выданный промокод: переводит расчёт скидки (`previewBonus`) в слова. */
import { bonusCap, reviewBonusText } from "@shop/core/bonuses";
import type { LooseT } from "@shop/core/i18n";
import type { OrderReviews, ReviewBonusOffer } from "@shop/core/types";
import { BonusCoupon } from "@shop/ui/review";
import type { DeckKit } from "./deck-kit";
import type { BonusPreview } from "./order-draft";

type Offer = Pick<ReviewBonusOffer, "percent" | "maxDiscountMinor">;

/** «до 100 ₴», а без потолка — «−5%». */
export function offerAmount(offer: Offer, t: LooseT, money: DeckKit["money"]): string {
  const cap = bonusCap(offer);
  return cap === null ? t("reviews.bonus.percent", { n: offer.percent }) : t("reviews.deck.upTo", { sum: money(cap) });
}

function nextText(p: BonusPreview, top: Offer, { t, money }: DeckKit): string {
  if (p.state === "start") return t("reviews.deck.top", { d: offerAmount(top, t, money) });
  if (!p.next) return t("reviews.deck.max");
  const d = offerAmount(p.next.offer, t, money);
  return p.hasPhoto ? t("reviews.deck.next", { n: p.next.photos, d }) : t("reviews.deck.first", { d });
}

export function OrderReviewCoupon({ order, preview, kit }: { order: OrderReviews; preview: BonusPreview | null; kit: DeckKit }) {
  const { t, money } = kit;
  const { code, steps } = order.bonus;
  if (!preview) return code ? <p className="text-[13px] font-medium text-[var(--muted)]">{t("reviews.deck.spent")}</p> : null;
  const { offer } = preview;
  return (
    <div className="flex flex-col gap-2.5">
      <BonusCoupon
        title={t("reviews.offer.title")}
        amount={offer ? offerAmount(offer, t, money) : money(0)}
        percent={offer && bonusCap(offer) !== null ? t("reviews.bonus.percent", { n: offer.percent }) : null}
        steps={steps.map(({ offer: o }) => (bonusCap(o) === null ? t("reviews.bonus.percent", { n: o.percent }) : money(o.maxDiscountMinor)))}
        reached={preview.reached}
        expected={preview.expected}
        status={t(`reviews.deck.${preview.state}`)}
        next={nextText(preview, steps[steps.length - 1].offer, kit)}
      />
      {code && (
        <div className="flex items-center gap-2 rounded-[var(--r)] border border-dashed border-[var(--accent)] bg-[var(--surface)] py-1.5 pl-3 pr-1.5">
          <div className="min-w-0 flex-1">
            <p className="truncate font-display text-[16px] font-bold tracking-[.06em] text-[var(--ink)]">{code.code}</p>
            <p className="text-[12px] font-medium text-[var(--muted)]">
              {reviewBonusText(code, t, money)}
              {code.expiresAt && ` · ${t("reviews.bonus.until", { date: kit.date(code.expiresAt) })}`}
            </p>
          </div>
          {kit.copy(code.code)}
        </div>
      )}
    </div>
  );
}
