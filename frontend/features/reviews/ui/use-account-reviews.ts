"use client";

import { useQuery } from "@tanstack/react-query";
import { isCaseBonus } from "@shop/core/bonuses";
import { type BonusCode } from "@shop/core/types";
import { useReviewOrders } from "@shop/customer/review/use-review-orders";
import { useAccessToken } from "@/lib/auth";
import { reviewKeys, reviewsApi } from "@/features/reviews/api";
import { reviewsScreenState } from "../model/state";

/** The three lists of the reviews screen and the flags derived from them. */
export function useAccountReviews() {
  const token = useAccessToken();

  const { query: pending, orders, changed: pendingChanged } = useReviewOrders({ api: reviewsApi, enabled: !!token });
  const mine = useQuery({
    queryKey: reviewKeys.mine(),
    queryFn: () => reviewsApi.mine(),
    enabled: !!token,
  });
  const bonuses = useQuery({
    queryKey: reviewKeys.bonuses,
    queryFn: () => reviewsApi.bonuses(),
    // Case prize codes live in their order and the cart offer, not among the review bonuses.
    select: (list: BonusCode[]) => list.filter((b) => !isCaseBonus(b)),
    enabled: !!token,
  });

  const { loading, failed, nothing } = reviewsScreenState({
    hasToken: !!token,
    queries: [pending, mine, bonuses],
    showPending: orders.length > 0,
    mineCount: mine.data?.length ?? 0,
    bonusCount: bonuses.data?.length ?? 0,
  });

  function refetchAll() {
    void pending.refetch();
    void mine.refetch();
    void bonuses.refetch();
  }

  return {
    pending: orders,
    pendingChanged,
    mine: mine.data ?? [],
    bonuses: bonuses.data ?? [],
    loading,
    failed,
    nothing,
    refetchAll,
  };
}
