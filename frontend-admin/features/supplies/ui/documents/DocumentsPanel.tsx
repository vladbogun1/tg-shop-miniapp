"use client";

import { ImagePlus, Lock, PencilLine, RotateCw, Undo2, X } from "lucide-react";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { Select } from "@/components/ui/Select";
import { cn } from "@/lib/cn";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { pictures } from "../../model/format";
import type { SupplyField, SupplyOrder, SupplyPicture } from "../../model/types";
import type { ValueKind } from "../../model/value";
import { useDesk } from "../../queries/desk";
import { useOriginal, useSuppliersQuery } from "../../queries/supplies";
import { EditableValue } from "../ledger/EditableValue";
import type { OriginalAt } from "./OriginalViewer";
import { useReading } from "./ReadingNotes";

export interface DocumentActions {
  onOriginal(at: OriginalAt): void;
  onAddPictures(): void;
  onAddLine(documentId: string | null): void;
}

/** Документы поставки: сами скрины и то, что с них прочитано о заказе целиком. */
export function DocumentsPanel({ actions }: { actions: DocumentActions }) {
  const { view, editable } = useDesk();
  return (
    <div className="flex flex-col gap-3">
      {view.orders.map((o) => (
        <Document key={o.id} order={o} actions={actions} />
      ))}
      {editable && (
        <div className="flex flex-wrap gap-2">
          <Button icon={<ImagePlus className="h-4 w-4" />} onClick={actions.onAddPictures}>
            Добавить скрины
          </Button>
          <Button variant="ghost" icon={<PencilLine className="h-4 w-4" />} onClick={() => actions.onAddLine(null)}>
            Вписать товар
          </Button>
        </div>
      )}
    </div>
  );
}

const FIELDS: { field: SupplyField; label: string; kind: ValueKind; finance?: boolean }[] = [
  { field: "SELLER", label: "Продавец", kind: "text" },
  { field: "ORDER_NO", label: "Номер заказа", kind: "text" },
  { field: "ORDERED_ON", label: "Дата заказа", kind: "date" },
  { field: "TOTAL", label: "К оплате", kind: "money", finance: true },
];

const CURRENCIES = [
  { value: "CNY", label: "Юань ¥" },
  { value: "USD", label: "Доллар $" },
  { value: "EUR", label: "Евро €" },
  { value: "PLN", label: "Злотый zł" },
  { value: "UAH", label: "Гривна ₴" },
];

function Document({ order, actions }: { order: SupplyOrder; actions: DocumentActions }) {
  const { view } = useDesk();
  const skipped = order.fields.UPLOAD === "SKIP";
  const menu = useDocumentMenu(order, actions);
  const title = order.pictures.length > 0 ? pictures(order.pictures.length) : "Вписано вручную";
  return (
    <section className={cn("panel p-4", skipped && "opacity-60")}>
      <div className="mb-3 flex min-h-9 items-center justify-between gap-2">
        <h2 className="text-[15px] font-semibold">
          {title}
          {skipped && " · не входит в заказ"}
        </h2>
        {menu.length > 0 && <ActionMenu title={title} items={menu} label="Действия с документом" />}
      </div>
      {order.pictures.length > 0 && (
        <ul className="mb-4 grid grid-cols-3 gap-2 sm:grid-cols-4 lg:grid-cols-6">
          {order.pictures.map((p) => (
            <Shot key={p.fileId} order={order} picture={p} onOpen={() => actions.onOriginal({ documentId: order.id, fileId: p.fileId })} />
          ))}
        </ul>
      )}
      {!skipped && (
        <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2">
          <Supplier order={order} />
          <CurrencyChoice order={order} />
          {FIELDS.filter((f) => !f.finance || view.finance).map((f) => (
            <div key={f.field} className="min-w-0">
              <dt className="field-label">{f.label}</dt>
              <dd className="text-[15px]">
                <EditableValue field={f.field} target={order.id} server={order.fields[f.field]} kind={f.kind} label={f.label} empty="Не указано" />
              </dd>
            </div>
          ))}
        </dl>
      )}
    </section>
  );
}

function Supplier({ order }: { order: SupplyOrder }) {
  const desk = useDesk();
  const suppliers = useSuppliersQuery();
  const value = desk.value("SUPPLIER", order.id, order.fields.SUPPLIER);
  const list = (suppliers.data ?? []).filter((s) => !s.archived || s.id === value);
  if (!desk.editable) {
    return (
      <div>
        <dt className="field-label">Поставщик</dt>
        <dd className="text-[15px]">{list.find((s) => s.id === value)?.name ?? "Не указан"}</dd>
      </div>
    );
  }
  return (
    <Select label="Поставщик" value={value} placeholder="Не указан" options={list.map((s) => ({ value: s.id, label: s.name }))} onChange={(v) => desk.edit("SUPPLIER", order.id, v, order.fields.SUPPLIER)} />
  );
}

function CurrencyChoice({ order }: { order: SupplyOrder }) {
  const desk = useDesk();
  const value = desk.value("CURRENCY", order.id, order.fields.CURRENCY);
  if (!desk.view.finance) return null;
  if (!desk.editable) {
    return (
      <div>
        <dt className="field-label">Валюта</dt>
        <dd className="text-[15px]">{CURRENCIES.find((c) => c.value === value)?.label ?? "Не указана"}</dd>
      </div>
    );
  }
  return <Select label="Валюта" value={value} placeholder="Не указана" options={CURRENCIES} onChange={(v) => desk.edit("CURRENCY", order.id, v, order.fields.CURRENCY)} />;
}

function useDocumentMenu(order: SupplyOrder, actions: DocumentActions): MenuItem[] {
  const desk = useDesk();
  const read = useReading();
  const confirm = useConfirm();
  if (!desk.editable) return [];
  const upload = (value: string) => desk.edit("UPLOAD", order.id, value, order.fields.UPLOAD);
  if (order.fields.UPLOAD === "SKIP") return [{ key: "back", label: "Вернуть в заказ", icon: <Undo2 className="h-4 w-4" />, onSelect: () => upload("") }];
  const items: MenuItem[] = [{ key: "line", label: "Вписать товар в этот заказ", icon: <PencilLine className="h-4 w-4" />, onSelect: () => actions.onAddLine(order.id) }];
  if (order.pictures.length === 0) return items;
  const again = async () => {
    const ok = await confirm({ title: "Перечитать скрины?", message: "Исправленное вами останется. Если новое чтение даст другие числа, сначала покажем, что изменилось.", confirmLabel: "Перечитать" });
    if (ok) await read("START", order.id);
  };
  if (!order.reading?.active) items.push({ key: "read", label: "Перечитать", icon: <RotateCw className="h-4 w-4" />, onSelect: () => void again() });
  items.push({ key: "skip", label: "Убрать эти скрины из заказа", hint: "Можно вернуть", icon: <X className="h-4 w-4" />, danger: true, onSelect: () => upload("SKIP") });
  return items;
}

function Shot({ order, picture, onOpen }: { order: SupplyOrder; picture: SupplyPicture; onOpen: () => void }) {
  const { view } = useDesk();
  const { url, failed } = useOriginal(view.id, { documentId: order.id, fileId: picture.fileId }, view.finance);
  if (!view.finance) {
    return (
      <li className="grid aspect-[3/4] place-items-center rounded-[var(--r-md)] bg-[var(--surface-2)] p-2 text-center text-[12px] text-[var(--text-muted)]">
        <Lock className="h-5 w-5" aria-label="Скрин видит админ с «Финансами»" />
      </li>
    );
  }
  return (
    <li>
      <button type="button" onClick={onOpen} aria-label={`Открыть ${picture.name}`} className="focusable block aspect-[3/4] w-full overflow-hidden rounded-[var(--r-md)] border border-[var(--line)] bg-white">
        {url ? <img src={url} alt="" className="h-full w-full object-cover object-top" /> : <span className={cn("block h-full w-full", failed ? "bg-[var(--surface-3)]" : "shimmer")} />}
      </button>
    </li>
  );
}
