"use client";

/** Отправитель одного кабинета: контакт, телефон и отделения отправки. Контрагент и контакты приходят из кабинета НП. */
import { useState } from "react";
import { Save } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { formatDateTime } from "@shop/core/time";
import { Input } from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";
import { useSaveSender } from "../../account-queries";
import type { SenderConfig } from "../../model/types";
import { SenderBranches } from "./SenderBranches";

export function SenderForm({ accountId, saved }: { accountId: string; saved: SenderConfig }) {
  const [draft, setDraft] = useState<SenderConfig>(saved);
  const save = useSaveSender(accountId);
  const dirty = JSON.stringify(draft) !== JSON.stringify(saved);
  const patch = (p: Partial<SenderConfig>) => setDraft((d) => ({ ...d, ...p }));
  const pickContact = (ref: string) => {
    const c = draft.contacts.find((x) => x.ref === ref);
    patch({ contactRef: ref, contactName: c?.name ?? draft.contactName, phone: c?.phone || draft.phone });
  };
  return (
    <>
      <div className="card-2 min-w-0 rounded-[var(--r-md)] px-3.5 py-3 text-[13px]">
        <div className="break-words font-semibold text-[var(--text)]">{draft.counterpartyName}</div>
        <div className="text-[12px] text-[var(--text-faint)]">
          {draft.ownershipForm === "PrivatePerson" ? "ФОП" : (draft.ownershipForm ?? "")}
          {draft.loadedAt ? ` · загружено ${formatDateTime(draft.loadedAt)}` : ""}
        </div>
      </div>
      <div className="grid gap-3 sm:grid-cols-2">
        {draft.contacts.length > 0 ? (
          <Select
            label="Контактное лицо"
            value={draft.contactRef}
            options={draft.contacts.map((c) => ({ value: c.ref, label: c.name }))}
            onChange={pickContact}
          />
        ) : (
          <Input id={`np-contact-${accountId}`} label="Контактное лицо" value={draft.contactName ?? ""} readOnly />
        )}
        <Input id={`np-phone-${accountId}`} label="Телефон отправителя" inputMode="tel" value={draft.phone} onChange={(e) => patch({ phone: e.target.value })} />
      </div>
      <SenderBranches name={accountId} cfg={draft} onChange={setDraft} />
      <div className="flex flex-wrap items-center justify-end gap-2">
        {dirty && <span className="text-[12px] font-semibold text-[var(--accent-hi)]">Не сохранено</span>}
        <Button
          variant="accent"
          className="max-sm:w-full"
          loading={save.isPending}
          disabled={!dirty}
          icon={<Save className="h-4 w-4" />}
          onClick={() => save.mutate(draft)}
        >
          Сохранить отправителя
        </Button>
      </div>
    </>
  );
}
