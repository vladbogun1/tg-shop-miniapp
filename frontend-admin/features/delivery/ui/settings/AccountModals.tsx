"use client";

/** Окна кабинета НП: новый кабинет, другой ключ, название. Ключ живёт только в поле окна и после закрытия пропадает. */
import { useState, type FormEvent } from "react";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { Input } from "@/components/ui/Input";
import { useAddAccount, useChangeAccountKey, useRenameAccount } from "../../account-queries";
import type { NpAccount } from "../../model/types";

const NAME_MAX = 60;

function KeyInput({ value, onChange, hint }: { value: string; onChange: (v: string) => void; hint: string }) {
  return (
    <Input
      id="np-account-key"
      label="Ключ API"
      type="password"
      autoComplete="new-password"
      autoCapitalize="off"
      spellCheck={false}
      value={value}
      onChange={(e) => onChange(e.target.value)}
      hint={hint}
    />
  );
}

function FormModal({
  title,
  submit,
  busy,
  ready,
  dirty,
  onSubmit,
  onClose,
  children,
}: {
  title: string;
  submit: string;
  busy: boolean;
  ready: boolean;
  dirty: boolean;
  onSubmit: () => void;
  onClose: () => void;
  children: React.ReactNode;
}) {
  const send = (e: FormEvent) => {
    e.preventDefault();
    if (ready && !busy) onSubmit();
  };
  return (
    <Modal
      open
      onClose={onClose}
      title={title}
      size="sm"
      closeOnBackdrop={false}
      dirty={dirty && !busy}
      footer={
        <>
          <ModalCancel disabled={busy} />
          <Button variant="accent" type="submit" form="np-account-form" loading={busy} disabled={!ready}>
            {submit}
          </Button>
        </>
      }
    >
      <form id="np-account-form" onSubmit={send} className="flex min-w-0 flex-col gap-4">
        {children}
      </form>
    </Modal>
  );
}

export function AddAccountModal({ onClose }: { onClose: () => void }) {
  const [name, setName] = useState("");
  const [key, setKey] = useState("");
  const add = useAddAccount(onClose);
  return (
    <FormModal
      title="Новый кабинет"
      submit="Добавить кабинет"
      busy={add.isPending}
      ready={name.trim() !== "" && key.trim() !== ""}
      dirty={name !== "" || key !== ""}
      onSubmit={() => add.mutate({ name: name.trim(), key: key.trim() })}
      onClose={onClose}
    >
      <Input id="np-account-name" label="Название для себя" value={name} maxLength={NAME_MAX} autoComplete="off" onChange={(e) => setName(e.target.value)} hint="Его увидите в настройках и в заказах" />
      <KeyInput value={key} onChange={setKey} hint="Проверим его в Новой Почте. После сохранения будут видны только последние 4 символа" />
      <p className="text-[13px] leading-snug text-[var(--text-muted)]">Новый кабинет ничего не создаёт, пока вы не выберете ему отделение отправки и не переключите на него новые ТТН.</p>
    </FormModal>
  );
}

export function ChangeKeyModal({ account, onClose }: { account: NpAccount; onClose: () => void }) {
  const [key, setKey] = useState("");
  const change = useChangeAccountKey(account.id, onClose);
  return (
    <FormModal
      title={`Ключ кабинета «${account.name}»`}
      submit="Сохранить ключ"
      busy={change.isPending}
      ready={key.trim() !== ""}
      dirty={key !== ""}
      onSubmit={() => change.mutate(key.trim())}
      onClose={onClose}
    >
      <KeyInput value={key} onChange={setKey} hint="Подойдёт только ключ того же кабинета Новой Почты. Для другого человека добавьте новый кабинет" />
    </FormModal>
  );
}

export function RenameModal({ account, onClose }: { account: NpAccount; onClose: () => void }) {
  const [name, setName] = useState(account.name);
  const rename = useRenameAccount(account.id, onClose);
  const changed = name.trim() !== account.name;
  return (
    <FormModal title="Название кабинета" submit="Сохранить" busy={rename.isPending} ready={changed && name.trim() !== ""} dirty={changed} onSubmit={() => rename.mutate(name.trim())} onClose={onClose}>
      <Input id="np-account-name" label="Название для себя" value={name} maxLength={NAME_MAX} autoComplete="off" onChange={(e) => setName(e.target.value)} />
    </FormModal>
  );
}
