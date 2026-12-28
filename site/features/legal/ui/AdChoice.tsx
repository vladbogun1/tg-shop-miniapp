"use client";

import { AdChoice as Choice } from "@shop/customer/ads/choice";
import { useT } from "@/i18n/context";
import { ads } from "@/lib/ads";
import { useSession } from "@/features/auth";

/** Политика конфиденциальности: отказаться от событий TikTok или вернуть их. */
export function AdChoice() {
  const t = useT();
  const { status } = useSession();
  return <Choice ads={ads} signedIn={status === "authed"} t={t} />;
}
