"use client";

import { usePathname } from "next/navigation";
import { InstallBanner, PushOfferBanner } from "@/components/pwa/Banners";
import { ReleaseBanner, useUnseenReleases } from "@/features/whats-new/view/ReleaseBanner";
import { usePwa } from "@/lib/pwa";
import { isFullscreenPage } from "./nav-config";
import { topBanner } from "./top-banner";

/** Плашки над страницей по очереди важности (`topBanner`). */
export function TopBanners() {
  const pathname = usePathname();
  const { updateReady } = usePwa();
  const { data, isPending } = useUnseenReleases();
  const show = topBanner({
    pathname,
    fullscreen: isFullscreenPage(pathname),
    updateReady,
    loading: isPending,
    unseen: data?.count ?? 0,
  });
  return (
    <>
      {show === "whats-new" && data && <ReleaseBanner count={data.count} title={data.title ?? ""} lastId={data.lastId} />}
      {show === "offers" && <InstallBanner />}
      {/* Смонтирован всегда: он ещё и продлевает подписку этого устройства на push. */}
      <PushOfferBanner hidden={show !== "offers"} />
    </>
  );
}
