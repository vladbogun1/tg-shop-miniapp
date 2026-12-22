"use client";

import { Trash2 } from "lucide-react";
import { useState } from "react";
import { resolveImageFull, resolveImageSrc } from "@/lib/image";
import { Lightbox } from "@shop/ui/overlay";
import type { AdminReview } from "../model/types";

/**
 * Фото покупателя: видны на сайте сразу, без проверки, поэтому неподходящее можно убрать по одному, не скрывая весь
 * отзыв. Уже выданный бонус при этом остаётся.
 */
export function ReviewPhotos({ review: r, busy, onRemove }: { review: AdminReview; busy: boolean; onRemove: (photoId: number) => void }) {
  const [open, setOpen] = useState<string | null>(null);
  if (r.photos.length === 0) return null;
  return (
    <>
      <ul className="flex flex-wrap gap-3" aria-label="Фото покупателя">
        {r.photos.map((p, i) => (
          <li key={p.id} className="flex w-[104px] flex-col overflow-hidden rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)]">
            <button type="button" onClick={() => setOpen(p.key)} aria-label={`Открыть фото ${i + 1}`} className="focusable block h-[104px] w-full">
              {/* eslint-disable-next-line @next/next/no-img-element -- размер режет imgproxy */}
              <img src={resolveImageSrc(p.key, 240)} alt="" loading="lazy" className="h-full w-full object-cover" />
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={() => onRemove(p.id)}
              aria-label={`Убрать фото ${i + 1}`}
              className="focusable inline-flex h-8 items-center justify-center gap-1 border-t border-[var(--line)] text-[12px] text-[var(--text-muted)] hover:text-[var(--danger-ink)] disabled:opacity-50 pointer-coarse:h-10"
            >
              <Trash2 className="h-3.5 w-3.5" aria-hidden />
              Убрать
            </button>
          </li>
        ))}
      </ul>
      <Lightbox src={open && resolveImageFull(open)} onClose={() => setOpen(null)} />
    </>
  );
}
