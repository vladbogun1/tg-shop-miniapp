"use client";

import { useState } from "react";
import { Modal } from "@shop/ui/overlay";
import { ProductPickModal } from "@/features/product";
import type { RozetkaItemRow } from "../api";
import { useLinkListing } from "../queries";

interface Picked {
  id: string;
  title: string;
  variants?: { id?: string; name: string; stock?: number }[] | null;
}

/**
 * Привязка товара Розетки к нашему: выбрать товар, а если у него есть варианты — вариант
 * (товар с вариантами продаётся по варианту, один товар Розетки = один вариант).
 */
export function LinkFlow({ item, onDone }: { item: RozetkaItemRow | null; onDone: () => void }) {
  const link = useLinkListing();
  const [product, setProduct] = useState<Picked | null>(null);

  function close() {
    setProduct(null);
    onDone();
  }

  function submit(p: Picked, variantId: string | null) {
    if (!item) return;
    link.mutate(
      { externalItemId: item.id, externalTitle: item.name, productId: p.id, variantId: variantId ?? undefined },
      { onSuccess: close },
    );
  }

  function onPick(p: Picked) {
    const variants = (p.variants ?? []).filter((v) => !!v.id);
    if (variants.length === 0) submit(p, null);
    else setProduct(p);
  }

  const variants = (product?.variants ?? []).filter((v) => !!v.id);
  return (
    <>
      <ProductPickModal
        open={!!item && !product}
        title={item ? `Товар магазина для «${item.name}»` : "Товар магазина"}
        onClose={close}
        onPick={onPick}
      />
      <Modal open={!!product} onClose={close} size="sm" title="Какой вариант продаётся на Розетке?">
        <div className="flex flex-col gap-3">
          <p className="text-[13px] text-[var(--text-muted)]">{product?.title}</p>
          <div className="flex flex-wrap gap-2">
            {variants.map((v) => (
              <button
                key={v.id}
                type="button"
                disabled={link.isPending}
                onClick={() => product && submit(product, v.id ?? null)}
                className="nb-chip nb-press h-9 px-3 text-[13px] text-[var(--text-muted)] hover:border-[var(--line-strong)] hover:text-[var(--text)]"
              >
                {v.name} · {v.stock ?? 0} шт
              </button>
            ))}
          </div>
        </div>
      </Modal>
    </>
  );
}
