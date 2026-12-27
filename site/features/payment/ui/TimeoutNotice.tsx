"use client";

/** The order was cancelled because nobody paid for it in time: the way to order again. */
import dynamic from "next/dynamic";
import type { OrderDetail } from "@shop/core/types";
import { ButtonLink } from "@/components/ui/ButtonLink";
import { useGuestTOrNull } from "@/i18n/guest-order";
import { useI18n } from "@/i18n/context";
import { withChunkStub } from "@shop/ui/chunk-stub";
import { TimeoutCard } from "./TimeoutCard";

const GuestTimeout = dynamic(() => withChunkStub(import("./GuestTimeout").then((m) => m.GuestTimeout)), { loading: () => <div className="shimmer h-24" /> });

export function TimeoutNotice({ order }: { order: OrderDetail }) {
  const { t, href } = useI18n();
  const guestT = useGuestTOrNull();
  if (guestT) return <GuestTimeout order={order} t={guestT} />;
  return (
    <TimeoutCard title={t("pay.timeout")} text={t("pay.timeoutText")}>
      <ButtonLink href={href("/catalog")} variant="surface" size="sm" className="mt-3">
        {t("common.toCatalog")}
      </ButtonLink>
    </TimeoutCard>
  );
}
