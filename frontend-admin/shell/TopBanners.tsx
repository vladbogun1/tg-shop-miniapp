"use client";

import { usePathname } from "next/navigation";
import { InstallBanner, PushOfferBanner } from "@/components/pwa/Banners";
import { ReleaseBanner, useUnseenReleases } from "@/features/whats-new/view/ReleaseBanner";
import { RecapBanner, useRecapAvailable, useRecapSeen } from "@/features/year-recap/view/RecapBanner";
import { usePwa } from "@/lib/pwa";
import { isFullscreenPage } from "./nav-config";
import { topBanner } from "./top-banner";

/** Плашки над страницей по очереди важности (`topBanner`). */
export function TopBanners() {
  const pathname = usePathname();
  const { updateReady } = usePwa();
  const { data, isPending } = useUnseenReleases();
  const recapAvailable = useRecapAvailable();
  const recapSeen = useRecapSeen();
  const show = topBanner({
    pathname,
    fullscreen: isFullscreenPage(pathname),
    updateReady,
    loading: isPending,
    unseen: data?.count ?? 0,
    recap: recapAvailable && !recapSeen,
  });
  return (
    <>
      <RecapBanner show={show === "recap"} />
      {show === "whats-new" && data && <ReleaseBanner count={data.count} title={data.title ?? ""} lastId={data.lastId} />}
      {show === "offers" && <InstallBanner />}
      {/* Смонтирован всегда: он ещё и продлевает подписку этого устройства на push. */}
      <PushOfferBanner hidden={show !== "offers"} />
    </>
  );
}
