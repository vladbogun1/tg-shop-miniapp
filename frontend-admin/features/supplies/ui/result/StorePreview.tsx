"use client";

import { formatAdminSpec, useCategoriesQuery, useSpecAttributesQuery } from "@/features/catalog";
import type { AdminProduct } from "@/features/product";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";

/** Витрина без витрины: то же фото, цена, описание и характеристики, что откроет покупатель. */
export function StorePreview({ product: p }: { product: AdminProduct }) {
  const categories = useCategoriesQuery();
  const attributes = useSpecAttributesQuery(p.categoryId ?? undefined, Boolean(p.categoryId));
  const { variants = [], stock = 0 } = p;
  const category = categories.data?.find((c) => c.id === p.categoryId);
  const specs = (attributes.data ?? []).flatMap((a) => {
    const value = formatAdminSpec(a, p.specs?.[a.key]);
    return value === null ? [] : [{ key: a.key, label: a.labelRu, value }];
  });
  return (
    <article className="flex flex-col gap-3 text-[14px] leading-snug">
      <Photos images={p.images ?? []} title={p.title} />
      <div>
        {category && <span className="text-[12px] text-[var(--text-muted)]">{category.name}</span>}
        <h3 className="break-words font-display text-[18px] font-bold leading-tight">{p.title}</h3>
        {variants.length > 0 && <span className="text-[13px] text-[var(--text-muted)]">{variants.map((v) => v.name).join(" · ")}</span>}
      </div>
      <div className="flex items-baseline justify-between gap-3">
        <span className="tabular font-display text-[22px] font-bold">{p.priceMinor > 0 ? money(p.priceMinor) : "Цена не указана"}</span>
        <span className={stock > 0 ? "text-[13px] text-[#54D98A]" : "text-[13px] text-[var(--text-muted)]"}>{stock > 0 ? "В наличии" : "Скоро в наличии"}</span>
      </div>
      <p className="whitespace-pre-line break-words text-[var(--text-muted)]">{p.description || "Описания пока нет."}</p>
      <Specs items={specs} />
    </article>
  );
}

function Photos({ images, title }: { images: NonNullable<AdminProduct["images"]>; title: string }) {
  return (
    <>
      <Image imageKey={images[0]?.url ?? null} alt={title} size={600} className="aspect-square w-full rounded-[var(--r-lg)] sm:mx-auto sm:max-w-[320px]" />
      {images.length > 1 && <span className="text-center text-[12px] text-[var(--text-muted)]">Ещё фото: {images.length - 1}</span>}
    </>
  );
}

function Specs({ items }: { items: readonly { key: string; label: string; value: string }[] }) {
  if (items.length === 0) return null;
  return (
        <dl className="panel divide-y divide-[var(--line)] px-3 text-[13px]">
          {items.map((s) => (
            <div key={s.key} className="flex items-baseline justify-between gap-3 py-2">
              <dt className="text-[var(--text-muted)]">{s.label}</dt>
              <dd className="min-w-0 break-words text-right">{s.value}</dd>
            </div>
          ))}
        </dl>
  );
}
