"use client";

import { useState, type FormEvent, type ReactNode } from "react";
import { Button } from "@shop/ui/admin-button";
import { Input } from "@/components/ui/Input";
import { useMailConnect } from "../queries";

interface Props {
  initialAddress: string;
  onClose?: () => void;
  /** Кнопка рядом с «Сохранить»: забыть ящик, пароль которого больше не читается. */
  clearButton?: ReactNode;
}

/** Ящик и пароль приложения. Сервер проверяет вход сразу, поэтому опечатка не сохранится. */
export function MailAccountForm({ initialAddress, onClose, clearButton }: Props) {
  const [address, setAddress] = useState(initialAddress);
  const [password, setPassword] = useState("");
  const connect = useMailConnect(() => {
    setPassword("");
    onClose?.();
  });
  const ready = address.trim() !== "" && password.trim() !== "";

  function submit(e: FormEvent) {
    e.preventDefault();
    if (ready && !connect.isPending) connect.mutate({ address: address.trim(), password });
  }

  return (
    <form noValidate autoComplete="off" onSubmit={submit} className="flex min-w-0 flex-col gap-3">
      <Input
        label="Почта Gmail"
        type="email"
        inputMode="email"
        autoComplete="off"
        maxLength={254}
        placeholder="shop@gmail.com"
        value={address}
        onChange={(e) => setAddress(e.target.value)}
      />
      <Input
        label="Пароль приложения"
        type="password"
        autoComplete="new-password"
        value={password}
        onChange={(e) => setPassword(e.target.value)}
        hint="16 букв от Google, не обычный пароль от почты. Хранится зашифрованным, посмотреть его потом нельзя."
      />
      <p className="text-[12.5px] leading-snug text-[var(--text-muted)]">
        Где взять: включите в аккаунте Google двухэтапную аутентификацию, затем откройте{" "}
        <a className="text-[var(--accent-ink)] underline" href="https://myaccount.google.com/apppasswords" target="_blank" rel="noreferrer">
          Пароли приложений
        </a>{" "}
        и создайте новый.
      </p>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="accent" loading={connect.isPending} disabled={!ready}>
          Проверить и сохранить
        </Button>
        {onClose && (
          <Button type="button" variant="surface" disabled={connect.isPending} onClick={onClose}>
            Отмена
          </Button>
        )}
        {clearButton}
      </div>
    </form>
  );
}
