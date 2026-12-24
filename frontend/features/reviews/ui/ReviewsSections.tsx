"use client";

import { Gift } from "lucide-react";
import { ReviewOrders } from "@shop/customer/review/orders";
import { useT } from "@/i18n/context";
import type { MyReview } from "@/features/reviews/api";
import type { BonusCode, OrderReviews } from "@shop/core/types";
import { BonusCodeCard } from "./BonusCodeCard";
import { useDeckKit } from "./deck-kit";
import { MyReviewCard } from "./MyReviewCard";

/** Orders waiting for reviews, one of them open. */
function PendingSection({ orders, onChanged }: { orders: OrderReviews[]; onChanged: (order: OrderReviews) => void }) {
  const t = useT();
  const kit = useDeckKit();
  return (
    <section>
      <h2 className="eyebrow mb-1 px-0.5">{t("reviews.account.pending")}</h2>
      <p className="mb-3 px-0.5 text-[13px] font-medium text-white/85">{t("reviews.pending.hint")}</p>
      <ReviewOrders orders={orders} kit={kit} onChanged={onChanged} />
    </section>
  );
}

function MineSection({ reviews }: { reviews: MyReview[] }) {
  const t = useT();
  return (
    <section>
      <h2 className="eyebrow mb-3 px-0.5">{t("reviews.account.mine")}</h2>
      <div className="flex flex-col gap-3">
        {reviews.map((r, i) => (
          <MyReviewCard key={r.id} review={r} index={i} />
        ))}
      </div>
    </section>
  );
}

function BonusesSection({ bonuses }: { bonuses: BonusCode[] }) {
  const t = useT();
  return (
    <section>
      <h2 className="eyebrow mb-3 flex items-center gap-2 px-0.5">
        <Gift className="h-3.5 w-3.5" strokeWidth={2.5} aria-hidden />
        {t("reviews.account.bonuses")}
      </h2>
      <div className="flex flex-col gap-2">
        {bonuses.map((b) => (
          <BonusCodeCard key={b.code} bonus={b} />
        ))}
      </div>
      <p className="mt-2 px-0.5 text-[11px] text-[var(--faint)]">{t("reviews.bonus.howTo")}</p>
    </section>
  );
}

/** Pending reviews, my reviews and review bonuses — each shown only when it has something. */
export function ReviewsSections({
  pending,
  onPendingChanged,
  mine,
  bonuses,
}: {
  pending: OrderReviews[];
  onPendingChanged: (order: OrderReviews) => void;
  mine: MyReview[];
  bonuses: BonusCode[];
}) {
  return (
    <div className="flex flex-col gap-6">
      {pending.length > 0 && <PendingSection orders={pending} onChanged={onPendingChanged} />}
      {mine.length > 0 && <MineSection reviews={mine} />}
      {bonuses.length > 0 && <BonusesSection bonuses={bonuses} />}
    </div>
  );
}
