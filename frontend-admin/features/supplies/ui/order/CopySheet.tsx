"use client";

import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { useDesk } from "../../queries/desk";
import { useStartSupply } from "../../queries/start";

/** Заказать то же самое ещё раз: новый черновик, эта поставка не меняется. */
export function CopySheet({ onClose }: { onClose(): void }) {
  const { view } = useDesk();
  const { busy, start } = useStartSupply();
  return (
    <Modal
      open
      onClose={onClose}
      title="Создать копию?"
      size="dialog"
      backClose="supply-copy"
      footer={
        <Button variant="accent" size="lg" className="w-full" loading={busy} onClick={() => start({ copyOf: view.id })}>
          Создать черновик
        </Button>
      }
    >
      <dl className="flex flex-col gap-3 text-[14px] leading-snug">
        <div>
          <dt className="font-semibold">Скопируем</dt>
          <dd className="text-[var(--text-muted)]">Поставщика, товары и количество. Закупку впишете заново: цены могли измениться.</dd>
        </div>
        <div>
          <dt className="font-semibold">Не скопируем</dt>
          <dd className="text-[var(--text-muted)]">Скрины, номер заказа, доставку, коробки и приход.</dd>
        </div>
      </dl>
      <p className="mt-4 text-[13px] text-[var(--text-muted)]">Остатки не изменятся, пока вы не примете товар.</p>
    </Modal>
  );
}
