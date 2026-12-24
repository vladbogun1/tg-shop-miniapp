"use client";

/**
 * Просмотр фото отзыва на весь экран. Лента с `scroll-snap`: листается пальцем силами браузера, стрелками — на ПК.
 * Без анимации закрытия: зависший «уход» слоя framer-motion на iOS перехватывал нажатия (см. PresenceLayer).
 */
import { ChevronLeft, ChevronRight, X } from "lucide-react";
import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { useOverlayLayer } from "../overlay/overlay-stack";
import { useBackToClose } from "../overlay/use-back-close";
import { useDialogFocus } from "../overlay/use-dialog-focus";
import type { PhotoSrc, PhotoStripTexts } from "./types";

const ROUND = "tap absolute z-10 grid h-11 w-11 place-items-center rounded-full border border-[var(--line-strong)] bg-[rgba(20,20,22,.85)] text-[var(--ink)]";

export function PhotoViewer({
  photos,
  start,
  src,
  texts,
  onClose,
}: {
  photos: { id: number; key: string }[];
  start: number;
  src: PhotoSrc;
  texts: PhotoStripTexts;
  onClose: () => void;
}) {
  const close = useBackToClose(true, onClose, { marker: "reviewPhoto" });
  useOverlayLayer(true, close);
  const focusRef = useDialogFocus();
  const track = useRef<HTMLDivElement>(null);
  const [index, setIndex] = useState(start);

  function go(to: number, behavior: ScrollBehavior = "smooth") {
    const el = track.current;
    if (el) el.scrollTo({ left: to * el.clientWidth, behavior });
  }

  // До первой отрисовки: иначе мелькнёт первое фото вместо нажатого.
  useLayoutEffect(() => {
    const el = track.current;
    if (el) el.scrollLeft = start * el.clientWidth;
  }, [start]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const el = track.current;
      if (!el || (e.key !== "ArrowRight" && e.key !== "ArrowLeft")) return;
      e.preventDefault();
      el.scrollBy({ left: e.key === "ArrowRight" ? el.clientWidth : -el.clientWidth, behavior: "smooth" });
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  return createPortal(
    <div ref={focusRef} role="dialog" aria-modal="true" aria-label={texts.photo(index + 1, photos.length)} className="fixed inset-0 z-[200] bg-[rgba(8,8,10,.96)]">
      <div
        ref={track}
        onScroll={(e) => setIndex(Math.round(e.currentTarget.scrollLeft / Math.max(1, e.currentTarget.clientWidth)))}
        className="no-scrollbar flex h-full w-full snap-x snap-mandatory overflow-x-auto overflow-y-hidden overscroll-contain"
      >
        {photos.map((p, i) => (
          <div key={p.id} onClick={close} className="flex h-full w-full shrink-0 snap-center snap-always items-center justify-center px-3 py-[72px]">
            {/* eslint-disable-next-line @next/next/no-img-element -- размер режет imgproxy */}
            <img
              src={src(p.key, 1600, true)}
              alt={texts.photo(i + 1, photos.length)}
              loading={Math.abs(i - start) <= 1 ? "eager" : "lazy"}
              decoding="async"
              onClick={(e) => e.stopPropagation()}
              className="max-h-full max-w-full rounded-[var(--r)] object-contain"
            />
          </div>
        ))}
      </div>
      <button type="button" onClick={close} aria-label={texts.close} className={`${ROUND} right-4`} style={{ top: "calc(14px + var(--safe-top, 0px))" }}>
        <X className="h-6 w-6" strokeWidth={2.25} aria-hidden />
      </button>
      {photos.length > 1 && (
        <>
          <button type="button" onClick={() => go(index - 1)} disabled={index === 0} aria-label={texts.prev} className={`${ROUND} left-4 top-1/2 hidden -translate-y-1/2 disabled:opacity-40 md:grid`}>
            <ChevronLeft className="h-6 w-6" strokeWidth={2.25} aria-hidden />
          </button>
          <button
            type="button"
            onClick={() => go(index + 1)}
            disabled={index === photos.length - 1}
            aria-label={texts.next}
            className={`${ROUND} right-4 top-1/2 hidden -translate-y-1/2 disabled:opacity-40 md:grid`}
          >
            <ChevronRight className="h-6 w-6" strokeWidth={2.25} aria-hidden />
          </button>
          <p
            aria-hidden
            className="font-display absolute left-1/2 -translate-x-1/2 rounded-full border border-[var(--line)] bg-[var(--surface)] px-3 py-1 text-[13px] font-semibold tabular-nums text-[var(--ink)]"
            style={{ bottom: "calc(18px + var(--safe-bottom, 0px))" }}
          >
            {index + 1} / {photos.length}
          </p>
        </>
      )}
    </div>,
    document.body
  );
}
