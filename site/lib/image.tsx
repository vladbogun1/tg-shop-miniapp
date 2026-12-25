"use client";

/**
 * <Image> for the website (copied from the Mini App's lib/image.tsx).
 *
 * URL building lives in `@shop/shared` (product images go through imgproxy, signed `/api/media`
 * links for chat attachments are used verbatim). This file is only the presentation: lazy loading,
 * a neutral placeholder, a fixed box so nothing shifts, and a friendly fallback tile.
 */
import { useCallback, useState } from "react";
import { useNearViewport } from "@shop/ui/use-near-viewport";
import { imgproxySrcSet, resolveImageSrc as resolve } from "@shop/core/image";
import { IMAGE_BASE } from "@/lib/config";

export interface ImgProps {
  /** S3 object key (e.g. "products/uuid/file.jpg"), absolute url, or a signed /api/media link. */
  imageKey?: string | null;
  src?: string | null;
  alt: string;
  /** Target square size for imgproxy (px). Default 600. */
  size?: number;
  className?: string;
  /** First-screen image: loads immediately with high fetch priority. Everything else waits until it nears the viewport. */
  priority?: boolean;
  /** Load now, at normal priority (e.g. the neighbouring gallery slides, hidden by overflow). */
  eager?: boolean;
  /**
   * `sizes` for the rendered box (e.g. "(min-width:1024px) 300px, 50vw"). When given, the photo gets a
   * `srcset` up to `size`, so small screens download a smaller render.
   */
  sizes?: string;
  /** Optional extra classes for the inner <img> (e.g. hover zoom). */
  imgClassName?: string;
  /**
   * Show the WHOLE image (no crop): imgproxy `rs:fit` + CSS `object-contain`.
   * Use for chat photos, where the original aspect ratio matters.
   */
  fit?: boolean;
}

export function resolveImageSrc(value: string, size = 600, fit = false): string {
  // Same origin for everything: images via /img, signed chat media via /api/media.
  return resolve(value, { imageBase: IMAGE_BASE, apiBase: "", size, fit });
}

/**
 * Neutral 1×1 placeholder in the graphite of `--surface-2`, so a loading photo blends into the dark
 * ChiSetup card instead of flashing a light tile (it was a light grey from the old light theme).
 */
const BLUR =
  "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='8' height='8'%3E%3Crect width='8' height='8' fill='%23222222'/%3E%3C/svg%3E";

/** Everything the two <Image> layouts need, so each can be its own small component. */
interface ImgView {
  src: string;
  srcSet?: string;
  sizes?: string;
  alt: string;
  className?: string;
  imgClassName?: string;
  priority: boolean;
  near: boolean;
  attachNear: (el: HTMLElement | null) => void;
  loaded: boolean;
  attachImg: (el: HTMLImageElement | null) => void;
  onLoad: () => void;
  onError: () => void;
}

function ImageFallback({ alt, className }: { alt: string; className?: string }) {
  return (
    <div
      className={`flex items-center justify-center bg-[var(--surface-2)] ${className ?? ""}`}
      aria-label={alt}
      role="img"
    >
      <span className="text-2xl opacity-40">🖼️</span>
    </div>
  );
}

/** FIT: show the whole image at its natural aspect (no crop). The wrapper sizes to the image; `className` caps it. */
function FitImage({ v }: { v: ImgView }) {
  const { attachNear, attachImg, ...i } = v;
  return (
    <div ref={attachNear} className="relative flex justify-center overflow-hidden bg-[var(--surface-2)]">
      {!i.near && (
        <noscript>
          <img src={i.src} alt={i.alt} loading="lazy" decoding="async" className={`block h-auto w-auto object-contain ${i.className ?? ""}`} />
        </noscript>
      )}
      {i.near && <img
        ref={attachImg}
        src={i.src}
        alt={i.alt}
        fetchPriority={i.priority ? "high" : undefined}
        decoding="async"
        onLoad={i.onLoad}
        onError={i.onError}
        className={`block h-auto w-auto object-contain transition-opacity duration-500 ${
          i.className ?? ""
        } ${i.loaded ? "opacity-100" : "opacity-0"}`}
      />}
    </div>
  );
}

/** FILL: the photo covers its box (cropped), on a blurred placeholder until it loads. */
function FillImage({ v }: { v: ImgView }) {
  const { attachNear, attachImg, ...i } = v;
  return (
    <div ref={attachNear} className={`relative overflow-hidden ${i.className ?? ""}`}>
      {!i.loaded && (
        <img
          src={BLUR}
          alt=""
          aria-hidden
          className="absolute inset-0 h-full w-full scale-110 object-cover blur-md"
        />
      )}
      {!i.near && (
        // Until the photo nears the viewport there is no <img> at all, so the server HTML had only
        // the grey placeholder: crawlers that do not run JS (image search, link previews,
        // aggregators) saw no product photos. A <noscript> copy is ignored by every browser with
        // JS — no extra download, no change on screen.
        <noscript>
          <img src={i.src} srcSet={i.srcSet} sizes={i.srcSet ? i.sizes : undefined} alt={i.alt} loading="lazy" decoding="async" className="h-full w-full object-cover" />
        </noscript>
      )}
      {i.near && <img
        ref={attachImg}
        src={i.src}
        srcSet={i.srcSet}
        sizes={i.srcSet ? i.sizes : undefined}
        alt={i.alt}
        fetchPriority={i.priority ? "high" : undefined}
        decoding="async"
        onLoad={i.onLoad}
        onError={i.onError}
        className={`h-full w-full object-cover transition-[opacity,transform] duration-500 ${
          i.loaded ? "opacity-100" : "opacity-0"
        } ${i.imgClassName ?? ""}`}
      />}
    </div>
  );
}

export function Image({
  imageKey,
  src,
  alt,
  size = 600,
  className,
  priority = false,
  eager = false,
  sizes,
  fit = false,
  imgClassName,
}: ImgProps) {
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState(false);
  // Server-rendered <img> elements can finish loading BEFORE React hydrates and attaches onLoad,
  // which would leave them invisible forever. Checking `complete` when the node attaches covers it.
  const attachImg = useCallback((el: HTMLImageElement | null) => {
    if (el && el.complete) {
      if (el.naturalWidth > 0) setLoaded(true);
      else if (el.currentSrc) setFailed(true);
    }
  }, []);

  const raw = src ?? imageKey ?? null;
  const finalSrc = raw ? resolveImageSrc(raw, size, fit) : null;
  const srcSet = raw && sizes ? imgproxySrcSet(raw, IMAGE_BASE, size, fit) : undefined;
  const [near, attachNear] = useNearViewport(priority || eager);

  if (!finalSrc || failed) return <ImageFallback alt={alt} className={className} />;

  const view: ImgView = {
    src: finalSrc,
    srcSet,
    sizes,
    alt,
    className,
    imgClassName,
    priority,
    near,
    attachNear,
    loaded,
    attachImg,
    onLoad: () => setLoaded(true),
    onError: () => setFailed(true),
  };
  return fit ? <FitImage v={view} /> : <FillImage v={view} />;
}
