"use client";

/** Обратные действия: вернуть заказ в сверку, собрать разделённую строку, вернуть перенесённую домой. */
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { units } from "../../model/format";
import { goodsOf } from "../../model/goods";
import type { Pair } from "../../model/ledger";
import { useOrderActions } from "../../queries/order";
import { ReasonSheet } from "../common/ReasonSheet";
import { Thing } from "../common/Thing";

export function ReopenSheet({ onClose }: { onClose(): void }) {
  const { busy, reopen } = useOrderActions();
  const say = async (reason: string) => {
    if (!(await reopen(reason))) return;
    toast.success("Поставку снова можно править");
    onClose();
  };
  return (
    <ReasonSheet title="Вернуть в сверку?" reasons={["Нашли ошибку в заказе", "Продавец изменил заказ"]} action="Вернуть в сверку" variant="accent" busy={busy} onSay={(reason) => void say(reason)} onClose={onClose}>
      Поставку снова можно будет править. На склад ничего не приходило, остатки не изменятся.
    </ReasonSheet>
  );
}

export function JoinSheet({ pair, onClose }: { pair: Pair; onClose(): void }) {
  const { busy, join } = useOrderActions();
  const go = async () => {
    if (!(await join(pair.position.id))) return;
    toast.success("Строка собрана");
    onClose();
  };
  return (
    <LineSheet pair={pair} title="Собрать строку?" action="Собрать" busy={busy} onGo={() => void go()} onClose={onClose}>
      Все части снова станут одной строкой заказа. Товары, выбранные для частей, сбросятся на товар всей строки.
    </LineSheet>
  );
}

export function TakeBackSheet({ pair, source, onClose }: { pair: Pair; source: string; onClose(): void }) {
  const { busy, takeBack } = useOrderActions();
  const go = async () => {
    if (!(await takeBack(source, [pair.position.id]))) return;
    toast.success(`Строка вернулась в №${source}`);
    onClose();
  };
  return (
    <LineSheet pair={pair} title={`Вернуть в №${source}?`} action="Вернуть" busy={busy} onGo={() => void go()} onClose={onClose}>
      Строка снова будет в поставке, с которой её купили.
    </LineSheet>
  );
}

function LineSheet({ pair, title, action, busy, children, onGo, onClose }: { pair: Pair; title: string; action: string; busy: boolean; children: string; onGo(): void; onClose(): void }) {
  return (
    <Modal
      open
      onClose={onClose}
      title={title}
      size="dialog"
      backClose="supply-line-back"
      footer={
        <Button variant="accent" size="lg" className="min-h-[52px] w-full" loading={busy} onClick={onGo}>
          {action}
        </Button>
      }
    >
      <div className="flex flex-col gap-3 text-[14px] leading-snug">
        <Thing goods={goodsOf(pair)}>
          <span className="block">{units(pair.position.qty ?? 0)}</span>
        </Thing>
        <p className="text-[var(--text-muted)]">{children}</p>
      </div>
    </Modal>
  );
}
