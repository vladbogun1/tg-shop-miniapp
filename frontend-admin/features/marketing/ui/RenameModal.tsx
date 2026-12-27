"use client";

import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { Input } from "@/components/ui/Input";
import type { AdLink } from "../model/types";
import { useUpdateAdLink } from "../queries";

export function RenameModal({ link, onClose }: { link: AdLink; onClose: () => void }) {
  const [name, setName] = useState(link.name);
  const update = useUpdateAdLink(onClose);
  const save = () => name.trim() && update.mutate({ code: link.code, patch: { name: name.trim() } });
  return (
    <Modal
      open
      onClose={onClose}
      title="Название ссылки"
      size="sm"
      footer={
        <>
          <ModalCancel />
          <Button variant="accent" loading={update.isPending} disabled={!name.trim()} onClick={save}>
            Сохранить
          </Button>
        </>
      }
    >
      <Input label="Название" autoFocus value={name} maxLength={120} onChange={(e) => setName(e.target.value)} onKeyDown={(e) => e.key === "Enter" && save()} hint="Сам адрес не изменится: в рекламе ничего менять не надо." />
    </Modal>
  );
}
