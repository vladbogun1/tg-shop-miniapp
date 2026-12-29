"use client";

import { ImageOff, Lock } from "lucide-react";
import { cn } from "@/lib/cn";
import { cropOf } from "../../model/crop";
import type { SupplyPicture, SupplyPlace, SupplyView } from "../../model/types";
import { useOriginal } from "../../queries/supplies";

export function pictureOf(view: SupplyView, fileId: string): SupplyPicture | null {
  for (const o of view.orders) for (const p of o.pictures) if (p.fileId === fileId) return p;
  return null;
}

function Closed({ icon: Icon, text, className }: { icon: typeof Lock; text: string; className?: string }) {
  return (
    <span className={cn("flex min-h-12 w-full items-center gap-2 rounded-[var(--r-md)] bg-[#EDEDEF] px-3 py-2 text-[12px] leading-snug text-[#6D6D73]", className)}>
      <Icon className="h-4 w-4 shrink-0" />
      {text}
    </span>
  );
}

/** Кусок настоящего скрина с этой строкой. Без «Финансов» скрина нет: на нём закупочные цены. */
export function OriginalCrop({ view, place, className }: { view: SupplyView; place: SupplyPlace; className?: string }) {
  const picture = pictureOf(view, place.fileId);
  const { url, failed } = useOriginal(view.id, place, view.finance);
  const crop = picture && cropOf(place, picture);
  if (!view.finance) return <Closed icon={Lock} text="Скрин видит админ с «Финансами»" className={className} />;
  if (failed || !crop) return <Closed icon={ImageOff} text="Скрин не открылся" className={className} />;
  return (
    <span className={cn("relative block w-full overflow-hidden rounded-[var(--r-md)] border border-[#E2E2E5] bg-white", className)} style={{ aspectRatio: String(crop.ratio) }}>
      {url ? (
        <img
          src={url}
          alt="Строка заказа на скрине"
          decoding="async"
          draggable={false}
          className="absolute h-auto max-w-none"
          style={{ width: `${crop.width}%`, left: `${crop.left}%`, top: `${crop.top}%` }}
        />
      ) : (
        <span className="absolute inset-0 animate-pulse bg-[#EDEDEF] motion-reduce:animate-none" />
      )}
    </span>
  );
}
