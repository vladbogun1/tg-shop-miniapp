"use client";

import { photoStripTexts } from "@shop/customer/review/texts";
import type { ReviewPhoto } from "@shop/core/types";
import { PhotoStrip } from "@shop/ui/review";
import { useT } from "@/i18n/context";
import { resolveImageSrc } from "@/lib/image";

/** Photos of a review: thumbnails that open full screen. Nothing when there are none. */
export function ReviewPhotoList({ photos }: { photos: ReviewPhoto[] }) {
  const t = useT();
  return <PhotoStrip photos={photos} src={resolveImageSrc} texts={photoStripTexts(t)} className="mt-3" />;
}
