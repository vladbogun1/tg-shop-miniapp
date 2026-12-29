"use client";

/**
 * Заказ без входа: вместо Telegram у покупателя e-mail и личная ссылка на заказ. Дошло ли последнее письмо,
 * «Изменить почту» (ошибся адресом — позвонил), «Отправить ссылку ещё раз», «Перевыпустить ссылку» (попала к чужим).
 */
import { Mail, MailWarning } from "lucide-react";
import { useState, type FormEvent } from "react";
import { formatDateTime } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { CopyButton } from "@/components/ui/CopyButton";
import { Input } from "@/components/ui/Input";
import type { GuestContact } from "../../api";
import { useGuestContactQuery, useGuestEmailMutation, useGuestLetterMutation } from "../../queries/guest";
import { Row } from "./section";

const LINK = "hit text-[13px] font-semibold text-[var(--accent-hi)] hover:underline disabled:opacity-50 pointer-coarse:py-2";

export function GuestContactRows({ orderId }: { orderId: string }) {
  const { data: contact, isError } = useGuestContactQuery(orderId);
  const [editing, setEditing] = useState(false);
  const confirm = useConfirm();
  const letter = useGuestLetterMutation(orderId);
  if (isError) return <Row icon={<Mail className="h-4 w-4" />}>Не удалось загрузить почту покупателя</Row>;
  if (!contact) return null;

  async function reissue() {
    const ok = await confirm({
      title: "Перевыпустить ссылку?",
      message: "Старая ссылка перестанет открывать заказ везде, где её открывали. Новая уйдёт покупателю письмом.",
      confirmLabel: "Перевыпустить",
      danger: true,
    });
    if (ok) letter.mutate({ close: true });
  }

  const failed = contact.letterStatus === "FAILED";
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Row icon={failed ? <MailWarning className="h-4 w-4 text-[var(--warn)]" /> : <Mail className="h-4 w-4" />}>
        <a href={`mailto:${contact.email}`} className="min-w-0 break-all font-semibold text-[var(--text)] hover:underline pointer-coarse:py-2.5">
          {contact.email}
        </a>
        <CopyButton value={contact.email} label="Скопировать e-mail" className="ml-auto" />
      </Row>
      <p className={failed ? "text-[12.5px] text-[var(--warn)]" : "text-[12.5px] text-[var(--text-muted)]"}>{letterText(contact)}</p>
      {editing ? (
        <EmailForm orderId={orderId} initial={contact.email} onClose={() => setEditing(false)} />
      ) : (
        <div className="flex flex-wrap gap-x-4 gap-y-1">
          <button type="button" className={LINK} onClick={() => setEditing(true)}>
            Изменить почту
          </button>
          <button type="button" className={LINK} disabled={letter.isPending} onClick={() => letter.mutate({ close: false })}>
            Отправить ссылку ещё раз
          </button>
          <button type="button" className={LINK} disabled={letter.isPending} onClick={() => void reissue()}>
            Перевыпустить ссылку
          </button>
        </div>
      )}
    </div>
  );
}

function letterText({ letterStatus, letterAt }: GuestContact): string {
  const at = letterAt ? `, ${formatDateTime(letterAt)}` : "";
  switch (letterStatus) {
    case "SENT":
      return `Без Telegram. Последнее письмо отправлено${at}`;
    case "PENDING":
      return "Без Telegram. Письмо в очереди, уйдёт в течение минуты";
    case "FAILED":
      return `Последнее письмо не дошло${at} — уточните адрес по телефону`;
    default:
      return "Без Telegram. Писем ещё не было";
  }
}

function EmailForm({ orderId, initial, onClose }: { orderId: string; initial: string; onClose: () => void }) {
  const [email, setEmail] = useState(initial);
  const save = useGuestEmailMutation(orderId, onClose);
  const value = email.trim().toLowerCase();

  function submit(e: FormEvent) {
    e.preventDefault();
    if (value && value !== initial) save.mutate(value);
  }

  return (
    <form noValidate onSubmit={submit} className="flex flex-col gap-2">
      <Input
        label="Новый e-mail"
        type="email"
        inputMode="email"
        autoComplete="off"
        autoFocus
        maxLength={254}
        value={email}
        onChange={(e) => setEmail(e.target.value)}
        hint="Старая ссылка перестанет работать, новая уйдёт на этот адрес."
      />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" size="sm" variant="accent" loading={save.isPending} disabled={!value || value === initial}>
          Сохранить и отправить
        </Button>
        <Button type="button" size="sm" variant="surface" disabled={save.isPending} onClick={onClose}>
          Отмена
        </Button>
      </div>
    </form>
  );
}
