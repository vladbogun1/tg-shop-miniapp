"use client";

/** Фото отзыва: лента миниатюр, нажатие открывает просмотр на весь экран. */
import { lazy, Suspense, useState } from "react";
import type { PhotoSrc, PhotoStripTexts } from "./types";
import { lazyChunkStub } from "../chunk-stub";

/** Просмотр грузится при первом открытии фото. */
const PhotoViewer = lazy(() => lazyChunkStub(import("./PhotoViewer").then((m) => ({ default: m.PhotoViewer }))));

export function PhotoStrip({ photos, src, texts, className = "" }: { photos?: { id: number; key: string }[]; src: PhotoSrc; texts: PhotoStripTexts; className?: string }) {
  const [open, setOpen] = useState<number | null>(null);
  // Сервер прежней версии (откат) фото не присылает.
  if (!photos?.length) return null;
  return (
    <>
      <ul className={`flex flex-wrap gap-2 ${className}`}>
        {photos.map((p, i) => (
          <li key={p.id}>
            <button
              type="button"
              onClick={() => setOpen(i)}
              aria-label={texts.photo(i + 1, photos.length)}
              className="tap block h-[76px] w-[76px] overflow-hidden rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] transition-colors hover:border-[var(--accent)] sm:h-[92px] sm:w-[92px]"
            >
              {/* eslint-disable-next-line @next/next/no-img-element -- размер режет imgproxy */}
              <img src={src(p.key, 240, false)} alt="" width={92} height={92} loading="lazy" decoding="async" className="h-full w-full object-cover" />
            </button>
          </li>
        ))}
      </ul>
      {open !== null && (
        <Suspense fallback={null}>
          <PhotoViewer photos={photos} start={open} src={src} texts={texts} onClose={() => setOpen(null)} />
        </Suspense>
      )}
    </>
  );
}
