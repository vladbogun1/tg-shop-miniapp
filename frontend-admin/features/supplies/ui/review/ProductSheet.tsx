"use client";

import { Modal } from "@shop/ui/overlay";
import type { Pair } from "../../model/ledger";
import { useDesk } from "../../queries/desk";
import { OriginalCrop } from "../ledger/OriginalCrop";
import { CandidateList } from "./CandidateList";

/** Выбор другого товара для строки: сверху то, что в заказе, ниже карточки магазина. */
export function ProductSheet({ pair, onClose }: { pair: Pair | null; onClose: () => void }) {
  const desk = useDesk();
  const p = pair?.position;
  const place = p?.places[0];
  return (
    <Modal open={pair !== null} onClose={onClose} title="Выберите товар" size="lg" backClose="supply-product">
      {pair && p && (
        <div className="flex flex-col gap-4">
          <div className="rounded-[var(--r-lg)] bg-[#FAFAFA] p-3 text-[#232326]">
            {place && <OriginalCrop view={desk.view} place={place} className="mb-2" />}
            <b className="block text-[14px]">{p.titleRu ?? p.title}</b>
            {(p.variantRu ?? p.variant) && <span className="text-[13px] text-[#6D6D73]">{p.variantRu ?? p.variant}</span>}
          </div>
          <CandidateList
            supplyId={desk.view.id}
            lineId={p.id}
            chosen={p.card?.value ?? null}
            busy={false}
            onPick={(value) => {
              desk.edit("PRODUCT", p.id, value, p.fields.PRODUCT);
              onClose();
            }}
          />
        </div>
      )}
    </Modal>
  );
}
