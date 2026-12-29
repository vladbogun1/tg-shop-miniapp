"use client";

/** Передать все заказы ФОПа, у которых ещё нет ТТН. Непереданные остаются на экране с причиной. */
import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { Select } from "@/components/ui/Select";
import { useMoveOrders } from "../queries";
import { movedText, ordersText } from "../model/sellers";
import type { MovedOrders, SellerView } from "../model/types";

export function MoveOrdersModal({ from, all, onClose }: { from: SellerView; all: SellerView[]; onClose: () => void }) {
  const others = all.filter((s) => s.id !== from.id);
  const [to, setTo] = useState((others.find((s) => s.main) ?? others[0]).id);
  const [result, setResult] = useState<MovedOrders | null>(null);
  const move = useMoveOrders(from.id, setResult);
  const target = others.find((s) => s.id === to) ?? others[0];
  return (
    <Modal
      open
      onClose={onClose}
      size="sm"
      title={`Передать заказы «${from.name}»`}
      closeOnBackdrop={!move.isPending}
      footer={
        result ? (
          <Button variant="accent" onClick={onClose}>
            Готово
          </Button>
        ) : (
          <>
            <ModalCancel disabled={move.isPending} />
            <Button variant="accent" loading={move.isPending} onClick={() => move.mutate(to)}>
              Передать
            </Button>
          </>
        )
      }
    >
      {result ? (
        <Result result={result} to={target.name} />
      ) : (
        <div className="flex min-w-0 flex-col gap-3 text-[14px] leading-relaxed text-[var(--text-muted)]">
          <Select label="Кому" value={to} options={others.map((s) => ({ value: s.id, label: s.name }))} onChange={setTo} />
          <p>
            {ordersText(from.toShip)} без ТТН. Дальше их отправит «{target.name}», и наложка придёт ему.
          </p>
          {target.notReady && <p className="text-[var(--warn)]">«{target.name}» пока не готов: {target.notReady}. Передать можно, но отправить заказы получится, только когда это исправите.</p>}
          <p>Заказы, оплаченные через кассу «{from.name}», останутся у него, если у «{target.name}» касса другая.</p>
        </div>
      )}
    </Modal>
  );
}

function Result({ result, to }: { result: MovedOrders; to: string }) {
  return (
    <div className="flex min-w-0 flex-col gap-2 text-[14px] text-[var(--text)]">
      <p>{movedText(result, to)}</p>
      {result.stayed.length > 0 && (
        <>
          <p className="text-[var(--text-muted)]">Остались на месте:</p>
          <ul className="thin-scroll flex max-h-56 flex-col gap-1 overflow-auto text-[13px] text-[var(--text-muted)]">
            {result.stayed.map((t) => (
              <li key={t} className="break-words">
                {t}
              </li>
            ))}
          </ul>
        </>
      )}
    </div>
  );
}
