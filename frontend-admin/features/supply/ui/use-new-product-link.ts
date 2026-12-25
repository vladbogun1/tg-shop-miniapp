"use client";

import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import type { SeedLine } from "@/features/procurement";

type ProductForSeed = {
  id: string;
  title: string;
  images?: { url?: string }[] | null;
  variants?: { id?: string | null; name?: string }[] | null;
};

function seedOfProduct(p: ProductForSeed | undefined): SeedLine[] | null {
  if (!p) return null;
  const imageUrl = p.images?.[0]?.url ?? null;
  if (p.variants && p.variants.length > 0) {
    return p.variants.map((v) => ({ productId: p.id, variantId: v.id ?? null, title: p.title, variantName: v.name ?? null, imageUrl }));
  }
  return [{ productId: p.id, variantId: null, title: p.title, variantName: null, imageUrl }];
}

/**
 * Глубокая ссылка «?newProduct=id»: когда каталог загружен, один раз отдаёт заготовку строк новой поставки и убирает
 * параметр из адреса. Заготовка считается при рендере (повтор той же ссылки после очистки адреса сработает снова).
 */
export function useNewProductLink(newProduct: string | null, products: ProductForSeed[] | undefined, open: (seed: SeedLine[]) => void) {
  const router = useRouter();
  const [openedFor, setOpenedFor] = useState<string | null>(null);
  if (!newProduct && openedFor) setOpenedFor(null);
  if (newProduct && products && openedFor !== newProduct) {
    setOpenedFor(newProduct);
    const seed = seedOfProduct(products.find((x) => x.id === newProduct));
    if (seed) open(seed);
  }
  const linkReady = !!newProduct && !!products;
  useEffect(() => {
    if (linkReady) router.replace("/preorders");
  }, [linkReady, router]);
}
