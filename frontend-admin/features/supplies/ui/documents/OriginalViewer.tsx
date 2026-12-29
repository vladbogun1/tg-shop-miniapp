"use client";

import { ChevronLeft, ChevronRight } from "lucide-react";
import { useRef, useState } from "react";
import { CenterSpinner } from "@/components/ui/Spinner";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { markOf } from "../../model/crop";
import type { SupplyPlace } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useOriginal } from "../../queries/supplies";

export type OriginalAt = { documentId: string; fileId: string } & Partial<SupplyPlace>;

/** Скрин целиком: на всю ширину, нужная строка обведена и сразу видна. */
export function OriginalViewer({ at, onClose }: { at: OriginalAt; onClose: () => void }) {
  const { view } = useDesk();
  const [shown, setShown] = useState(at);
  const all = view.orders.flatMap((o) => o.pictures.map((p) => ({ documentId: o.id, fileId: p.fileId })));
  const i = all.findIndex((p) => p.fileId === shown.fileId);
  const go = (step: number) => setShown(all[i + step]);
  return (
    <Modal
      open
      onClose={onClose}
      title={`Скрин ${i + 1} из ${all.length}`}
      size="lg"
      backClose="supply-original"
      footer={
        all.length > 1 && (
          <>
            <Button disabled={i <= 0} onClick={() => go(-1)} icon={<ChevronLeft className="h-4 w-4" />}>
              Назад
            </Button>
            <Button disabled={i < 0 || i >= all.length - 1} onClick={() => go(1)} iconRight={<ChevronRight className="h-4 w-4" />}>
              Дальше
            </Button>
          </>
        )
      }
    >
      <Sheet key={shown.fileId} at={shown} />
    </Modal>
  );
}

function Sheet({ at }: { at: OriginalAt }) {
  const { view } = useDesk();
  const { url, failed } = useOriginal(view.id, at, view.finance);
  const line = useRef<HTMLSpanElement>(null);
  const mark = at.right !== undefined ? markOf(at as SupplyPlace) : null;
  if (failed) return <p className="py-10 text-center text-[14px] text-[var(--text-muted)]">Скрин не открылся. Возможно, оригинал уже удалён.</p>;
  if (!url) return <CenterSpinner label="Открываем скрин" />;
  return (
    <div className="relative rounded-[var(--r-md)] bg-white">
      <img src={url} alt="Скрин заказа" className="block h-auto w-full rounded-[var(--r-md)]" onLoad={() => line.current?.scrollIntoView({ block: "center" })} />
      {mark && (
        <span
          ref={line}
          aria-hidden
          className="pointer-events-none absolute rounded-[6px] shadow-[0_0_0_3px_var(--accent),0_0_0_6px_rgba(255,102,0,.25)]"
          style={{ left: `${mark.left}%`, top: `${mark.top}%`, width: `${mark.width}%`, height: `${mark.height}%` }}
        />
      )}
    </div>
  );
}
