"use client";

/** Ссылка на товар магазина в чате — карточка с фото и ценой. Товара нет (скрыт, 404, сеть) — обычная ссылка. */
import { useQuery } from "@tanstack/react-query";
import type { MouseEvent, ReactNode } from "react";
import { chatProductKeys } from "./keys";

export interface LinkedProduct {
  id: string;
  title: string;
  priceMinor: number;
  currency?: string | null;
}

const STALE_MS = 5 * 60_000;

export function ProductLinkCard<P extends LinkedProduct>({
  slug,
  lang,
  fetchProduct,
  fallback,
  image,
  price,
  href,
  onOpen,
}: {
  slug: string;
  /** Язык ответа: название товара локализовано, кэш у языков раздельный. */
  lang: string;
  fetchProduct: (slug: string) => Promise<P>;
  fallback: ReactNode;
  image: (p: P) => ReactNode;
  price: (p: P) => string;
  href: (p: P) => string;
  /** Переход внутри приложения; новая вкладка (Ctrl, средняя кнопка) остаётся за браузером. */
  onOpen: (p: P) => void;
}) {
  const { data, isPending } = useQuery({
    queryKey: chatProductKeys.bySlug(slug, lang),
    queryFn: () => fetchProduct(slug),
    staleTime: STALE_MS,
    retry: false,
  });
  // Высота заготовки = высоте карточки: лента, прижатая к низу, не подпрыгивает, когда товар догрузился.
  if (isPending) return <div className="shimmer h-16 w-56 max-w-full rounded-[var(--r,6px)]" aria-hidden />;
  if (!data) return <>{fallback}</>;
  const onClick = (e: MouseEvent) => {
    if (e.ctrlKey || e.metaKey || e.shiftKey) return;
    e.preventDefault();
    onOpen(data);
  };
  return (
    <a
      href={href(data)}
      data-analytics="chat-product"
      onClick={onClick}
      className="flex h-16 w-64 max-w-full items-center gap-2.5 overflow-hidden rounded-[var(--r,6px)] border border-[var(--line)] bg-[rgba(0,0,0,.22)] pr-2.5 transition-colors hover:border-[var(--accent)]"
    >
      <span className="block h-16 w-16 shrink-0 overflow-hidden bg-[var(--surface-3)]">{image(data)}</span>
      <span className="min-w-0 flex-1">
        <span className="line-clamp-2 text-[13px] font-semibold leading-tight">{data.title}</span>
        <span className="mt-0.5 block text-[13px] font-bold tabular-nums text-[var(--accent-hi)]">{price(data)}</span>
      </span>
    </a>
  );
}
