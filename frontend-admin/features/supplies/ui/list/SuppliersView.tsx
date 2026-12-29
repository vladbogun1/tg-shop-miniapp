"use client";

/** Справочник поставщиков. Архивный остаётся в старых поставках, но в новых его не предлагаем. */
import { Archive, ArchiveRestore, Pencil, Plus, Store } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { EmptyState } from "@/components/ui/EmptyState";
import { Input } from "@/components/ui/Input";
import { QueryState } from "@/components/ui/QueryState";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Textarea } from "@/components/ui/Textarea";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import type { SupplierCard } from "../../model/types";
import { useSupplierActions, useSupplierBook } from "../../queries/suppliers";
import { ViewHead } from "./ViewHead";

const NAME_MAX = 255;
const NOTE_MAX = 1000;
type Shelf = "USED" | "ARCHIVED";

export function SuppliersView() {
  const [shelf, setShelf] = useState<Shelf>("USED");
  const [open, setOpen] = useState<SupplierCard | "NEW" | null>(null);
  const book = useSupplierBook(shelf === "ARCHIVED");
  const rows = book.data ?? [];
  return (
    <>
      <ViewHead
        title="Поставщики"
        subtitle="У кого заказываем. Название подставляется в новые поставки"
        actions={
          <Button variant="accent" icon={<Plus className="h-4 w-4" />} onClick={() => setOpen("NEW")}>
            Добавить поставщика
          </Button>
        }
      />
      <SegmentedControl
        className="mb-4"
        value={shelf}
        onChange={setShelf}
        options={[
          { value: "USED", label: "Действующие" },
          { value: "ARCHIVED", label: "Архив" },
        ]}
      />
      <QueryState isLoading={book.isLoading} isError={book.isError && !book.data} error={book.error} refetch={() => void book.refetch()} loadingLabel="Загружаем поставщиков">
        {rows.length === 0 ? (
          <EmptyState icon={Store} title={shelf === "USED" ? "Поставщиков пока нет" : "Архив пуст"} />
        ) : (
          <ul className="panel overflow-hidden">
            {rows.map((s) => (
              <Row key={s.id} supplier={s} onEdit={() => setOpen(s)} />
            ))}
          </ul>
        )}
      </QueryState>
      {open && <SupplierSheet supplier={open === "NEW" ? null : open} onClose={() => setOpen(null)} />}
    </>
  );
}

const nothing = () => undefined;

function Row({ supplier, onEdit }: { supplier: SupplierCard; onEdit(): void }) {
  const { busy, send } = useSupplierActions(nothing);
  const items: MenuItem[] = [
    { key: "edit", label: "Изменить", icon: <Pencil className="h-4 w-4" />, onSelect: onEdit },
    supplier.archived
      ? { key: "back", label: "Вернуть из архива", icon: <ArchiveRestore className="h-4 w-4" />, onSelect: () => send(supplier, { archived: false }) }
      : { key: "archive", label: "Убрать в архив", icon: <Archive className="h-4 w-4" />, onSelect: () => send(supplier, { archived: true }) },
  ];
  return (
    <li className="flex items-center gap-3 border-t border-[var(--line)] py-3 pl-4 pr-3 first:border-t-0">
      <div className="min-w-0 flex-1">
        <h3 className="break-words text-[15px] font-semibold">{supplier.name}</h3>
        {supplier.note && <p className="whitespace-pre-line break-words text-[13px] text-[var(--text-muted)]">{supplier.note}</p>}
      </div>
      <Link href={`/supplies?supplier=${supplier.id}`} className="focusable inline-flex min-h-9 shrink-0 items-center rounded-[var(--r-sm)] text-[13px] font-medium text-[var(--accent-hi)] hover:underline pointer-coarse:min-h-11">
        Его поставки
      </Link>
      <ActionMenu title={supplier.name} items={items} label={`Действия: ${supplier.name}`} busy={busy} />
    </li>
  );
}

function SupplierSheet({ supplier, onClose }: { supplier: SupplierCard | null; onClose(): void }) {
  const { busy, send } = useSupplierActions(onClose);
  const [name, setName] = useState(supplier?.name ?? "");
  const [note, setNote] = useState(supplier?.note ?? "");
  const said = { name: name.trim(), note: note.trim() };
  const changed = said.name !== (supplier?.name ?? "") || said.note !== (supplier?.note ?? "");
  return (
    <Modal
      open
      onClose={onClose}
      title={supplier ? "Поставщик" : "Новый поставщик"}
      size="dialog"
      dirty={changed}
      backClose="supply-supplier"
      footer={
        <Button variant="accent" size="lg" className="w-full" disabled={said.name === "" || !changed} loading={busy} onClick={() => send(supplier, said)}>
          {supplier ? "Сохранить" : "Добавить"}
        </Button>
      }
    >
      <div className="flex flex-col gap-4">
        <Input label="Название" value={name} maxLength={NAME_MAX} onChange={(e) => setName(e.target.value)} className="text-[16px]" />
        <Textarea label="Заметка для команды" value={note} maxLength={NOTE_MAX} rows={3} onChange={(e) => setNote(e.target.value)} className="text-[16px]" />
      </div>
    </Modal>
  );
}
