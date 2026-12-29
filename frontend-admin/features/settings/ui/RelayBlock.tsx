"use client";

import { useState, type FormEvent } from "react";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { Badge } from "@/components/ui/Badge";
import { Input } from "@/components/ui/Input";
import { formatIsoOrNull } from "@/lib/format-iso";
import type { Relay, RelayStatus } from "../api";
import { useMailTest, useRelayConnect, useRelayDisconnect } from "../queries";
import { RELAY_INFO, type RelayInfo } from "../model/relays";

interface Props {
  relay: Relay;
  /** null — не подключён. */
  status: RelayStatus | null;
  /** Почта магазина: на неё приходят ответы покупателей. */
  mailbox: string;
  /** Как уйдёт письмо, которое этот сервис не взял: «через Brevo», «с почты магазина». */
  spare: string;
  owner: boolean;
}

/** Отправка со своего домена. Почта магазина остаётся запасной, поэтому блок виден только при подключённой почте. */
export function RelayBlock({ relay, status, mailbox, spare, owner }: Props) {
  const { title } = RELAY_INFO[relay];
  const [editing, setEditing] = useState(false);
  return (
    <div className="mt-5 min-w-0 border-t border-[var(--line)] pt-5">
      <div className="mb-1 flex flex-wrap items-center gap-2">
        <h3 className="text-[14px] font-semibold text-[var(--ink)]">Отправка через {title}</h3>
        {status && <StateBadge r={status} />}
      </div>
      <p className="mb-3 break-words text-[13px] leading-snug text-[var(--text-muted)]">
        {status
          ? `Адрес отправителя: ${status.from}. Ответы покупателей приходят на ${mailbox}.`
          : `Письма пойдут со своего домена: так меньше шанс попасть в спам. Если ${title} не возьмёт письмо, оно уйдёт ${spare}.`}
      </p>
      {status && <Connected r={status} spare={spare} testable={!editing} />}
      {owner && (editing ? <RelayForm relay={relay} initialAddress={status?.from ?? ""} onClose={() => setEditing(false)} /> : (
        <div className="flex flex-wrap gap-2">
          <Button variant="surface" onClick={() => setEditing(true)}>
            {status ? "Сменить адрес или ключ" : `Подключить ${title}`}
          </Button>
          {status && <DisconnectRelay relay={relay} />}
        </div>
      ))}
      {!owner && !status && <p className="text-[13px] text-[var(--text-muted)]">Подключить может только главный админ.</p>}
    </div>
  );
}

function Connected({ r, spare, testable }: { r: RelayStatus; spare: string; testable: boolean }) {
  return (
    <>
      {!r.broken && <Usage r={r} spare={spare} />}
      <Problem r={r} spare={spare} />
      {!r.broken && testable && <TestLetter relay={r.relay} />}
    </>
  );
}

function StateBadge({ r }: { r: RelayStatus }) {
  if (r.broken) return <Badge tone="danger">Ключ не читается</Badge>;
  if (r.problem === "QUOTA") return <Badge tone="warn">Лимит исчерпан</Badge>;
  return r.problem ? <Badge tone="danger">Не принимает письма</Badge> : <Badge tone="ok">Работает</Badge>;
}

/** Доля лимита, с которой пора предупредить: письма ещё идут, но до полуночи по UTC их может не хватить. */
const NEARLY_USED_UP = 0.8;

function Usage({ r, spare }: { r: RelayStatus; spare: string }) {
  if (!r.usage) {
    return (
      <p className="mb-3 text-[13px] leading-snug text-[var(--text-muted)]">
        Сколько писем ушло за день, станет видно после первого письма.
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
          Лимит близко, осталось {Math.max(limit - used, 0)}. Когда он кончится, письма пойдут {spare}.
        </p>
      )}
      <p className="mt-1 text-[var(--text-muted)]">
        День считается по UTC: новый начинается в 02:00 по Киеву, летом в 03:00.
      </p>
    </div>
  );
}

const PROBLEMS = {
  QUOTA: ({ title, limitResets }: RelayInfo) => `Лимит ${title} исчерпан. ${limitResets}`,
  KEY: ({ title }: RelayInfo) => `${title} не принял ключ. Создайте новый и впишите его здесь.`,
  DOMAIN: ({ title }: RelayInfo) => `${title} не разрешает писать с этого адреса. Проверьте, что домен там подтверждён.`,
  OTHER: ({ title }: RelayInfo) => `${title} не взял последнее письмо.`,
} as const;

function Problem({ r, spare }: { r: RelayStatus; spare: string }) {
  if (r.broken) {
    return <p className="mb-3 text-[13px] leading-snug text-[var(--danger-ink)]">Ключ на этом сервере не читается, письма идут {spare}. Впишите ключ заново.</p>;
  }
  if (!r.problem) return null;
  const quota = r.problem === "QUOTA";
  return (
    <div className={`mb-3 min-w-0 text-[13px] leading-snug ${quota ? "text-[var(--warn)]" : "text-[var(--danger-ink)]"}`}>
      <p>{PROBLEMS[r.problem](RELAY_INFO[r.relay])} Такие письма уходят {spare}.</p>
      <p className="mt-1 break-words text-[12px] text-[var(--text-muted)]">
        {formatIsoOrNull(r.problemAt)} · {r.problemText}
      </p>
    </div>
  );
}

/** Письмо именно через этот сервис: видно, берёт ли он письма и куда они приходят — во «Входящие» или в спам. */
function TestLetter({ relay }: { relay: Relay }) {
  const { title } = RELAY_INFO[relay];
  const [to, setTo] = useState("");
  const test = useMailTest();

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!test.isPending) test.mutate({ to: to.trim() || undefined, via: relay });
  }

  return (
    <form noValidate onSubmit={submit} className="mb-3 flex min-w-0 flex-col gap-2 sm:flex-row sm:items-end">
      <div className="min-w-0 flex-1">
        <Input
          label={`Кому отправить пробное письмо через ${title}`}
          type="email"
          inputMode="email"
          maxLength={254}
          placeholder="Пусто — на почту магазина"
          value={to}
          onChange={(e) => setTo(e.target.value)}
        />
      </div>
      <Button type="submit" variant="surface" loading={test.isPending}>
        Проверить {title}
      </Button>
    </form>
  );
}

function RelayForm({ relay, initialAddress, onClose }: { relay: Relay; initialAddress: string; onClose: () => void }) {
  const info = RELAY_INFO[relay];
  const [address, setAddress] = useState(initialAddress);
  const [key, setKey] = useState("");
  const connect = useRelayConnect(relay, info.title, () => {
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
        placeholder={info.addressExample}
        value={address}
        onChange={(e) => setAddress(e.target.value)}
        hint={`На домене, подтверждённом в ${info.title}. Сам ящик создавать не нужно.`}
      />
      <Input
        label={`Ключ API ${info.title}`}
        type="password"
        autoComplete="new-password"
        value={key}
        onChange={(e) => setKey(e.target.value)}
        hint={`${info.keyHint} Хранится зашифрованным, посмотреть его потом нельзя.`}
      />
      <p className="text-[12.5px] leading-snug text-[var(--text-muted)]">
        Где взять: подтвердите домен в разделе{" "}
        <a className="text-[var(--accent)] underline" href={info.domainsUrl} target="_blank" rel="noreferrer">
          Domains
        </a>
        , затем создайте ключ в{" "}
        <a className="text-[var(--accent)] underline" href={info.keysUrl} target="_blank" rel="noreferrer">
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

function DisconnectRelay({ relay }: { relay: Relay }) {
  const { title } = RELAY_INFO[relay];
  const confirm = useConfirm();
  const remove = useRelayDisconnect(relay, title);
  const ask = async () => {
    const ok = await confirm({
      title: `Отключить ${title}?`,
      message: `Письма через ${title} уходить перестанут. Чтобы вернуть его, ключ придётся вписать заново.`,
      confirmLabel: "Отключить",
      danger: true,
    });
    if (ok) remove.mutate();
  };
  return (
    <Button variant="danger" loading={remove.isPending} onClick={ask}>
      Отключить {title}
    </Button>
  );
}
