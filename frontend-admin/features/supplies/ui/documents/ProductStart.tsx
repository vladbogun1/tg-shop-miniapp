"use client";

/** Начало поставки из карточки товара: товар уже известен, осталось сказать, сколько штук приехало или едет. */
import Link from "next/link";
import { useState } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { useProductsByIds, type AdminProduct } from "@/features/product";
import { Image } from "@/lib/image";
import { QtyStepper } from "@shop/ui/primitives";
import { units } from "../../model/format";
import { firstQty, goodsRows, goodsWishes } from "../../model/goods-start";
import { QTY_MAX } from "../../model/wanted";
import { useStartSupply } from "../../queries/start";
import { ActionBar } from "../common/ActionBar";

export function ProductStart({ productId }: { productId: string }) {
  const found = useProductsByIds([productId]);
  const product = found.data?.[0];
  return (
    <QueryState isLoading={found.isLoading} isError={found.isError && !found.data} error={found.error} refetch={() => void found.refetch()} loadingLabel="Открываем товар">
      {product ? <Goods key={product.id} product={product} /> : <p className="panel p-4 text-[14px] text-[var(--text-muted)]">Этого товара больше нет. Начните поставку со скринов заказа.</p>}
    </QueryState>
  );
}

function Goods({ product }: { product: AdminProduct }) {
  const { busy, start } = useStartSupply();
  const rows = goodsRows(product);
  const [qty, setQty] = useState(() => firstQty(rows));
  const goods = goodsWishes(product.id, rows, qty);
  const total = goods.reduce((n, g) => n + (g.qty ?? 0), 0);
  return (
    <>
      <div className="panel overflow-hidden">
        <div className="flex items-center gap-3 p-3 md:p-4">
          <Image src={product.images?.[0]?.url} alt="" size={120} className="h-14 w-14 shrink-0 rounded-[var(--r-md)] bg-white" />
          <h2 className="min-w-0 break-words text-[15px] font-semibold leading-snug">{product.title}</h2>
        </div>
        <ul aria-label="Сколько штук">
          {rows.map((r, i) => (
            <li key={r.variantId ?? ""} className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 border-t border-[var(--line)] p-3 md:px-4">
              <span className="min-w-0 text-[14px]">
                {r.variantId && <b className="block break-words font-semibold">{r.name}</b>}
                <span className="tabular text-[13px] text-[var(--text-muted)]">Сейчас на складе {units(r.stock)}</span>
              </span>
              <QtyStepper
                value={qty[i] ?? 0}
                min={rows.length === 1 ? 1 : 0}
                max={QTY_MAX}
                onChange={(n) => setQty(rows.map((_, k) => (k === i ? n : (qty[k] ?? 0))))}
                decreaseLabel={`Меньше: ${r.name}`}
                increaseLabel={`Больше: ${r.name}`}
              />
            </li>
          ))}
        </ul>
      </div>
      <p className="mt-3 text-[13px] text-[var(--text-muted)]">
        Товар едет в уже заведённой поставке?{" "}
        <Link href="/supplies" className="focusable rounded-[var(--r-sm)] font-medium text-[var(--accent-hi)] hover:underline">
          Откройте её
        </Link>{" "}
        и примите коробку там.
      </p>
      <ActionBar
        action="Создать поставку"
        note={total > 0 ? `В поставке ${units(total)} Закупку и остальные товары впишете в ней. Остаток пока не изменится` : "Укажите, сколько штук какого варианта"}
        loading={busy}
        disabled={total === 0}
        onAction={() => start({ goods })}
      />
    </>
  );
}
