import { useQuery } from "@tanstack/react-query";
import { STALE_TIME } from "@shop/core/query";
import type { BonusCode } from "@shop/core/types";
import { reviewKeys } from "@shop/customer/review/keys";
import { useSession } from "@/features/auth";
import { api } from "@/lib/api";

/** My review bonuses; empty until signed in, and a failed load just means no offer. */
export function useMyBonuses(): BonusCode[] {
  const session = useSession();
  const q = useQuery({
    // Same key as the account's "My bonuses", so a code used there is not offered here.
    queryKey: reviewKeys.bonuses,
    queryFn: () => api.reviews.bonuses(),
    enabled: session.status === "authed",
    staleTime: STALE_TIME.minute,
  });
  return q.data ?? [];
}
