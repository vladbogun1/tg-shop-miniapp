"use client";

import { PackageOpen } from "lucide-react";
import { newIdempotencyKey } from "@shop/core/http";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { UNKNOWN, type FoundGoods } from "../../model/count";
import { GoodsSearch } from "../review/GoodsSearch";

/** В коробке лежит то, чего нет в списке: найти это в магазине или записать своими словами. */
export function AddGoodsSheet({ start, onAdd, onClose }: { start: string; onAdd(goods: FoundGoods): void; onClose(): void }) {
  return (
    <Modal open onClose={onClose} title="Товара нет в списке" size="dialog" backClose="supply-add-goods">
      <GoodsSearch
        start={start}
        onPick={(card) => onAdd({ goods: card.value, title: card.title, variant: card.variant, picture: card.picture })}
        after={(typed) =>
          typed !== "" && (
            <div className="flex flex-col gap-1.5">
              <Button variant="outline" size="lg" icon={<PackageOpen className="h-4 w-4" />} onClick={() => onAdd({ goods: UNKNOWN + newIdempotencyKey(), title: typed, variant: null, picture: null })}>
                В магазине такого нет
              </Button>
              <span className="text-[12px] text-[var(--text-muted)]">Запишем как «{typed}» и отложим отдельно, на склад не зачислим</span>
            </div>
          )
        }
      />
    </Modal>
  );
}
