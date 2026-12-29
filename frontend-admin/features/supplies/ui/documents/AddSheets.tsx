"use client";

import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { suppliesApi } from "../../api";
import { pictures } from "../../model/format";
import type { NewLine } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useUploads } from "../../queries/uploads";
import { LineForm } from "./LineForm";
import { UploadZone } from "./UploadZone";

/** Ещё скрины того же заказа. */
export function AddPicturesSheet({ onClose }: { onClose: () => void }) {
  const desk = useDesk();
  const uploads = useUploads(false);
  const n = uploads.files.length;
  const busy = desk.lane.acting !== null;
  const send = async () => {
    const fileIds = uploads.files.map((f) => f.id);
    const done = await desk.act("documents", { fileIds }, (head) => suppliesApi.addDocuments(desk.view.id, fileIds, head), true);
    if (!done) return;
    if (!done.changed) toast.info("Эти скрины уже есть в поставке");
    else if (done.warnings.includes("SOME_ALREADY_HERE")) toast.info("Часть скринов уже была в поставке, добавили остальные");
    onClose();
  };
  return (
    <Modal
      open
      onClose={onClose}
      title="Добавить скрины"
      size="lg"
      backClose="supply-add-pictures"
      dirty={n > 0}
      footer={
        <Button variant="accent" size="lg" className="w-full" loading={busy} disabled={n === 0 || uploads.uploading} onClick={() => void send()}>
          {uploads.uploading ? "Загружаем скрины" : n > 0 ? `Прочитать ${pictures(n)}` : "Прочитать"}
        </Button>
      }
    >
      <UploadZone uploads={uploads} />
    </Modal>
  );
}

/** Товар, которого нет на скринах. */
export function AddLineSheet({ documentId, onClose }: { documentId: string | null; onClose: () => void }) {
  const desk = useDesk();
  const send = async (line: NewLine) => {
    const done = await desk.act("line", line, (head) => suppliesApi.addLine(desk.view.id, line, head), true);
    if (done) onClose();
  };
  return (
    <Modal open onClose={onClose} title="Вписать товар" size="dialog" backClose="supply-add-line">
      <LineForm documentId={documentId} finance={desk.view.finance} submit="Добавить" busy={desk.lane.acting !== null} onSubmit={(line) => void send(line)} />
    </Modal>
  );
}
