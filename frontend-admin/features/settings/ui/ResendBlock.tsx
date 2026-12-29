"use client";

import { useState, type FormEvent } from "react";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { Badge } from "@/components/ui/Badge";
import { Input } from "@/components/ui/Input";
import { formatIsoOrNull } from "@/lib/format-iso";
import type { ResendStatus } from "../api";
import { useResendConnect, useResendDisconnect } from "../queries";

interface Props {
  resend: ResendStatus | null;
  /** Почта магазина: на неё приходят ответы, и с неё уходят письма, которые Resend не взял. */
  mailbox: string;
  owner: boolean;
}

/** Отправка со своего домена. Почта магазина остаётся запасной, поэтому блок виден только при подключённой почте. */
export function ResendBlock({ resend, mailbox, owner }: Props) {
  const [editing, setEditing] = useState(false);
  return (
    <div className="mt-5 min-w-0 border-t border-[var(--line)] pt-5">
      <div className="mb-1 flex flex-wrap items-center gap-2">
        <h3 className="text-[14px] font-semibold text-[var(--ink)]">Отправка через Resend</h3>
        {resend && <StateBadge r={resend} />}
      </div>
      <p className="mb-3 break-words text-[13px] leading-snug text-[var(--text-muted)]">
        {resend
          ? `Письма уходят с ${resend.from}. Ответы покупателей приходят на ${mailbox}.`
          : "Письма пойдут со своего домена: так меньше шанс попасть в спам. Если Resend не возьмёт письмо, оно уйдёт с почты магазина."}
      </p>
      {resend && !resend.broken && <Usage r={resend} />}
      {resend && <Problem r={resend} />}
      {owner && (editing ? <ResendForm initialAddress={resend?.from ?? ""} onClose={() => setEditing(false)} /> : (
        <div className="flex flex-wrap gap-2">
          <Button variant="surface" onClick={() => setEditing(true)}>
            {resend ? "Сменить адрес или ключ" : "Подключить Resend"}
          </Button>
          {resend && <DisconnectResend />}
        </div>
      ))}
      {!owner && !resend && <p className="text-[13px] text-[var(--text-muted)]">Подключить может только главный админ.</p>}
    </div>
  );
}

function StateBadge({ r }: { r: ResendStatus }) {
  if (r.broken) return <Badge tone="danger">Ключ не читается</Badge>;
  if (r.problem === "QUOTA") return <Badge tone="warn">Лимит исчерпан</Badge>;
  return r.problem ? <Badge tone="danger">Не принимает письма</Badge> : <Badge tone="ok">Работает</Badge>;
}

/** Доля лимита, с которой пора предупредить: письма ещё идут, но до полуночи по UTC их может не хватить. */
const NEARLY_USED_UP = 0.8;

function Usage({ r }: { r: ResendStatus }) {
  if (!r.usage) {
    return (
      <p className="mb-3 text-[13px] leading-snug text-[var(--text-muted)]">
        Сколько писем ушло за день, станет видно после первого письма: число сообщает сам Resend.
      </p>
    );
  }
  const { used, limit } = r.usage;
  // Об исчерпанном лимите говорит Problem.
  const near = used >= limit * NEARLY_USED_UP && r.problem !== "QUOTA";
  return (
    <div className="mb-3 min-w-0 text-[13px] leading-snug">
      <p className="text-[var(--ink)]">
        Сегодня отправлено <b className="tabular-nums">{used} из {limit}</b> писем
      </p>
      {near && (
        <p className="mt-1 text-[var(--warn)]">
          Лимит близко, осталось {Math.max(limit - used, 0)}. Когда он кончится, письма пойдут с почты магазина.
        </p>
      )}
      <p className="mt-1 text-[var(--text-muted)]">
        День считается по UTC: новый начинается в 02:00 по Киеву, летом в 03:00.
      </p>
    </div>
  );
}

const PROBLEMS = {
  QUOTA: "Лимит Resend исчерпан. Дневной обновляется в полночь по UTC, месячный в начале следующего месяца оплаты.",
  KEY: "Resend не принял ключ. Создайте новый и впишите его здесь.",
  DOMAIN: "Resend не разрешает писать с этого адреса. Проверьте, что домен там подтверждён.",
  OTHER: "Resend не взял последнее письмо.",
} as const;

function Problem({ r }: { r: ResendStatus }) {
  if (r.broken) {
    return <p className="mb-3 text-[13px] leading-snug text-[var(--danger-ink)]">Ключ на этом сервере не читается, письма идут с почты магазина. Впишите ключ заново.</p>;
  }
  if (!r.problem) return null;
  const quota = r.problem === "QUOTA";
  return (
    <div className={`mb-3 min-w-0 text-[13px] leading-snug ${quota ? "text-[var(--warn)]" : "text-[var(--danger-ink)]"}`}>
      <p>{PROBLEMS[r.problem]} Такие письма уходят с почты магазина.</p>
      <p className="mt-1 break-words text-[12px] text-[var(--text-muted)]">
        {formatIsoOrNull(r.problemAt)} · {r.problemText}
      </p>
    </div>
  );
}

function ResendForm({ initialAddress, onClose }: { initialAddress: string; onClose: () => void }) {
  const [address, setAddress] = useState(initialAddress);
  const [key, setKey] = useState("");
  const connect = useResendConnect(() => {
    setKey("");
    onClose();
  });
  const ready = address.trim() !== "" && key.trim() !== "";

  function submit(e: FormEvent) {
    e.preventDefault();
    if (ready && !connect.isPending) connect.mutate({ address: address.trim(), key });
  }

  return (
    <form noValidate autoComplete="off" onSubmit={submit} className="flex min-w-0 flex-col gap-3">
      <Input
        label="Адрес отправителя"
        type="email"
        inputMode="email"
        autoComplete="off"
        maxLength={254}
        placeholder="orders@chisetup.com.ua"
        value={address}
        onChange={(e) => setAddress(e.target.value)}
        hint="На домене, подтверждённом в Resend. Сам ящик создавать не нужно."
      />
      <Input
        label="Ключ API Resend"
        type="password"
        autoComplete="new-password"
        value={key}
        onChange={(e) => setKey(e.target.value)}
        hint="Начинается с re_. Хватит доступа Sending access. Хранится зашифрованным, посмотреть его потом нельзя."
      />
      <p className="text-[12.5px] leading-snug text-[var(--text-muted)]">
        Где взять: подтвердите домен в разделе{" "}
        <a className="text-[var(--accent)] underline" href="https://resend.com/domains" target="_blank" rel="noreferrer">
          Domains
        </a>
        , затем создайте ключ в{" "}
        <a className="text-[var(--accent)] underline" href="https://resend.com/api-keys" target="_blank" rel="noreferrer">
          API Keys
        </a>
        . При сохранении на почту магазина придёт проверочное письмо.
      </p>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="accent" loading={connect.isPending} disabled={!ready}>
          Проверить и подключить
        </Button>
        <Button type="button" variant="surface" disabled={connect.isPending} onClick={onClose}>
          Отмена
        </Button>
      </div>
    </form>
  );
}

function DisconnectResend() {
  const confirm = useConfirm();
  const remove = useResendDisconnect();
  const ask = async () => {
    const ok = await confirm({
      title: "Отключить Resend?",
      message: "Письма снова будут уходить с почты магазина. Чтобы вернуть Resend, ключ придётся вписать заново.",
      confirmLabel: "Отключить",
      danger: true,
    });
    if (ok) remove.mutate();
  };
  return (
    <Button variant="danger" loading={remove.isPending} onClick={ask}>
      Отключить Resend
    </Button>
  );
}
