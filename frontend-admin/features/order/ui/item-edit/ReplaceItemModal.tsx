"use client";

/** «Заменить товар»: другой товар вместо позиции одним действием и с одним сообщением покупателю. */
import type { Product, ProductVariant } from "@shop/core/types";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { useMemo, useState } from "react";
import { priceInOrder, totalAfter, type ChangeReason, type OrderItem } from "../../model/item-history";
import { availableStock, canAddItem, filterPickable } from "../../model/item-picker";
import { useProductPickQuery, useReplaceOrderItem } from "../../queries/items";
import { PickList } from "../item-picker/PickList";
import { SelectedItem } from "../item-picker/SelectedItem";
import { canNotify, LeavingItem, NotifyToggle, ReasonChips, TotalShift, type ItemEditProps } from "./parts";

/** Что ставим вместо позиции `it`: товар, вариант, количество. */
function useNewGoods(it: OrderItem) {
  const [product, setProduct] = useState<Product | null>(null);
  const [variant, setVariant] = useState<ProductVariant | null>(null);
  const [qtyText, setQtyText] = useState(String(it.quantity));
  const qty = Math.max(0, parseInt(qtyText, 10) || 0);
  const same = product?.id === it.productId && (variant?.id ?? null) === it.variantId;
  const pick = (p: Product | null) => {
    setProduct(p);
    setVariant(null);
  };
  return { product, pick, variant, setVariant, qtyText, setQtyText, qty, same, ready: canAddItem(product, variant, qty) && !same };
}

type NewGoods = ReturnType<typeof useNewGoods>;

function GoodsPicker({ goods, gift, price }: { goods: NewGoods; gift: boolean; price: number }) {
  const [q, setQ] = useState("");
  const { data: products = [] } = useProductPickQuery(true);
  const filtered = useMemo(() => filterPickable(products, q), [products, q]);
  if (!goods.product) return <PickList q={q} onQ={setQ} products={filtered} onPick={goods.pick} />;
  return (
    <SelectedItem
      product={{ ...goods.product, priceMinor: price }}
      variant={goods.variant}
      onVariant={goods.setVariant}
      qtyText={goods.qtyText}
      qty={goods.qty}
      available={availableStock(goods.product, goods.variant)}
      onQtyText={goods.setQtyText}
      onQtyBlur={() => goods.qty < 1 && goods.setQtyText("1")}
      gift={gift}
      onReset={() => goods.pick(null)}
    />
  );
}

export function ReplaceItemModal({ order, it, onClose, onDone }: ItemEditProps) {
  const goods = useNewGoods(it);
  const [reason, setReason] = useState<ChangeReason>();
  const [notify, setNotify] = useState(true);
  const replace = useReplaceOrderItem(order.id);
  const { product, ready } = goods;
  const price = product ? priceInOrder(order, product, goods.variant?.id ?? null, it.gift) : 0;

  function submit() {
    if (!product || !ready) return;
    const body = {
      productId: product.id,
      variantId: goods.variant?.id,
      quantity: goods.qty,
      reason,
      notifyCustomer: notify && canNotify(order),
    };
    replace.mutate({ itemId: it.id!, body }, { onSuccess: onDone });
  }

  return (
    <Modal
      open
      onClose={onClose}
      size="md"
      closeOnBackdrop={false}
      dirty={!!product}
      title="Заменить товар"
      footer={
        <div className="flex w-full flex-wrap items-center justify-between gap-2">
          <NotifyToggle order={order} value={notify} onChange={setNotify} />
          <Button variant="accent" loading={replace.isPending} disabled={!ready} onClick={submit}>
            Заменить
          </Button>
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        <div>
          <div className="field-label mb-1.5">Убираем</div>
          <LeavingItem it={it} currency={order.currency} struck />
        </div>
        <div>
          <div className="field-label mb-1.5">Ставим вместо него{it.gift && " (тоже подарок, 0 ₴)"}</div>
          <GoodsPicker goods={goods} gift={it.gift} price={price} />
          {goods.same && <p className="mt-2 text-[12.5px] font-semibold text-[var(--warn)]">Это тот же товар — выберите другой</p>}
        </div>
        {product && (
          <>
            <ReasonChips value={reason} onChange={setReason} />
            <TotalShift order={order} after={totalAfter(order, it, it.gift ? 0 : price * goods.qty)} />
          </>
        )}
      </div>
    </Modal>
  );
}
