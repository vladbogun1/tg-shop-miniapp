"use client";

/** Когда приедет и чем: срок видят покупатели предзаказа, остальное — только админы. */
import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { shipmentDraft, shipmentOf, termMissing, type ShipmentDraft } from "../../model/order";
import type { SupplyTransportRequest } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useOrderActions } from "../../queries/order";

const ETA = [
  { value: "HIDDEN", label: "Не знаю" },
  { value: "DATE", label: "День" },
  { value: "RANGE", label: "Период" },
  { value: "APPROX", label: "Примерно" },
] as const;
const WAY = [
  { value: "SEA", label: "Море" },
  { value: "AIR", label: "Самолёт" },
  { value: "RAIL", label: "Поезд" },
  { value: "ROAD", label: "Машина" },
];
const TEXT_MAX = 120;

export function TermSheet({ onClose }: { onClose(): void }) {
  const { view } = useDesk();
  const { busy, transport } = useOrderActions();
  const [draft, setDraft] = useState<ShipmentDraft>(() => shipmentDraft(view.shipment));
  const set = (change: Partial<ShipmentDraft>) => setDraft({ ...draft, ...change });
  const missing = termMissing(draft);
  const save = async () => {
    // Перевозка передаётся целиком, вместе с этапом, который сейчас.
    if (!(await transport({ status: view.transport, shipment: shipmentOf(draft) } as SupplyTransportRequest))) return;
    toast.success("Срок и перевозка сохранены");
    onClose();
  };
  return (
    <Modal
      open
      onClose={onClose}
      title="Срок и перевозка"
      size="dialog"
      backClose="supply-term"
      footer={
        <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={missing !== null} loading={busy} onClick={() => void save()}>
          {missing ?? "Сохранить"}
        </Button>
      }
    >
      <div className="flex flex-col gap-4 text-[14px]">
        <div className="flex flex-col gap-2">
          <b className="text-[15px]">Когда приедет?</b>
          <SegmentedControl value={draft.eta as (typeof ETA)[number]["value"]} options={[...ETA]} onChange={(eta) => set({ eta })} />
          <p className="text-[13px] leading-snug text-[var(--text-muted)]">{draft.eta === "HIDDEN" ? "Без срока предзаказ открыть нельзя." : "Этот срок увидят покупатели."}</p>
        </div>
        {draft.eta !== "HIDDEN" && (
          <div className="grid gap-3 sm:grid-cols-2">
            {draft.eta !== "APPROX" && <Input label={draft.eta === "RANGE" ? "С" : "День"} type="date" className="text-[16px]" value={draft.from} onChange={(e) => set({ from: e.target.value })} />}
            {draft.eta !== "DATE" && <Input label={draft.eta === "RANGE" ? "По" : "Примерно к"} type="date" className="text-[16px]" value={draft.to} onChange={(e) => set({ to: e.target.value })} />}
          </div>
        )}
        <Select label="Чем едет" value={draft.way} options={WAY} onChange={(way) => set({ way })} placeholder="Не указано" />
        <Input label="Перевозчик" className="text-[16px]" maxLength={TEXT_MAX} value={draft.carrier} onChange={(e) => set({ carrier: e.target.value })} />
        <Input label="Номер отслеживания" className="text-[16px]" maxLength={TEXT_MAX} value={draft.tracking} onChange={(e) => set({ tracking: e.target.value })} />
      </div>
    </Modal>
  );
}
