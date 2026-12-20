"use client";

import { KeyRound, LogOut, RefreshCw, ShieldAlert } from "lucide-react";
import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { Badge } from "@/components/ui/Badge";
import { Input } from "@/components/ui/Input";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { formatIsoOrNull } from "@/lib/format-iso";
import type { RozetkaAccount } from "../api";
import { bpOf, COMMISSION_MAX_PERCENT, MODE_OPTIONS, percentOf } from "../model/format";
import { useCheckRozetka, useConnectRozetka, useDisconnectRozetka, useRozetkaSettings } from "../queries";

/** «Кабинет»: вход в магазин на Розетке, режим синхронизации и наценка. */
export function AccountTab({ account }: { account: RozetkaAccount }) {
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <ServerWarnings account={account} />
      {account.connected && <Connected account={account} />}
      {account.connected && <ModeAndCommission account={account} />}
      <CredentialsForm account={account} />
    </div>
  );
}

function ServerWarnings({ account }: { account: RozetkaAccount }) {
  const lines: string[] = [];
  if (!account.masterKeySet) lines.push("На сервере не задан MARKETPLACE_MASTER_KEY — пароль Розетки сохранить нельзя.");
  if (!account.httpEnabled) lines.push("На этом сервере запросы к Розетке выключены (ROZETKA_HTTP_ENABLED) — опрос заказов не идёт.");
  if (lines.length === 0) return null;
  return (
    <div className="card-2 flex gap-3 p-3 text-[13px] text-[var(--warn)]">
      <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" />
      <div className="flex min-w-0 flex-col gap-1">
        {lines.map((l) => (
          <p key={l}>{l}</p>
        ))}
      </div>
    </div>
  );
}

function Connected({ account }: { account: RozetkaAccount }) {
  const check = useCheckRozetka();
  const disconnect = useDisconnectRozetka();
  const confirm = useConfirm();
  const checkedAt = formatIsoOrNull(account.lastCheckAt);
  const polledAt = formatIsoOrNull(account.lastPollAt);

  async function onDisconnect() {
    const ok = await confirm({
      title: "Отключить кабинет Розетки?",
      message: "Пароль удалится, опрос заказов остановится. Привязки товаров и журнал заказов останутся.",
      confirmLabel: "Отключить",
      danger: true,
    });
    if (ok) disconnect.mutate();
  }

  return (
    <div className="panel flex min-w-0 flex-col gap-3 p-4">
      <div className="flex flex-wrap items-center gap-2">
        <b className="text-[15px] text-[var(--ink)]">{account.marketTitle ?? "Магазин"}</b>
        <span className="text-[12px] text-[var(--text-faint)]">№ {account.marketId} · {account.username}</span>
        {account.lastCheckOk === true && <Badge tone="ok">Вход работает</Badge>}
        {account.lastCheckOk === false && <Badge tone="danger">Вход не прошёл</Badge>}
      </div>
      <div className="grid gap-1 text-[12.5px] text-[var(--text-muted)]">
        {checkedAt && <span>Последняя проверка входа: {checkedAt}</span>}
        <span>Последний опрос заказов: {polledAt ?? "ещё не было"}</span>
        {account.lastError && <span className="break-words text-[var(--danger-ink)]">{account.lastError}</span>}
      </div>
      <div className="flex flex-wrap gap-2">
        <Button variant="surface" icon={<RefreshCw className="h-4 w-4" />} loading={check.isPending} onClick={() => check.mutate()}>
          Проверить вход
        </Button>
        <Button variant="ghost" icon={<LogOut className="h-4 w-4" />} loading={disconnect.isPending} onClick={() => void onDisconnect()}>
          Отключить
        </Button>
      </div>
    </div>
  );
}

function ModeAndCommission({ account }: { account: RozetkaAccount }) {
  const save = useRozetkaSettings();
  const [commission, setCommission] = useState(percentOf(account.commissionBp));
  const bp = bpOf(commission, COMMISSION_MAX_PERCENT);
  const changed = bp !== null && bp !== account.commissionBp;

  return (
    <div className="panel flex min-w-0 flex-col gap-4 p-4">
      <div className="flex min-w-0 flex-col gap-1.5">
        <span className="field-label">Режим</span>
        <SegmentedControl options={MODE_OPTIONS} value={account.mode} onChange={(mode) => save.mutate({ mode })} />
        <p className="text-[12px] leading-snug text-[var(--text-faint)]">
          Тень: магазин раз в 2 минуты читает заказы Розетки и показывает их во вкладке «Заказы». На Розетке ничего не меняется,
          остатки не списываются, в доске заказов их пока нет.
        </p>
      </div>
      <div className="flex min-w-0 flex-wrap items-end gap-2">
        <div className="w-[140px]">
          <Input
            label="Комиссия Розетки, %"
            inputMode="decimal"
            value={commission}
            onChange={(e) => setCommission(e.target.value)}
            error={bp === null ? `0…${COMMISSION_MAX_PERCENT}` : undefined}
          />
        </div>
        <Button variant="surface" disabled={!changed} loading={save.isPending} onClick={() => bp !== null && save.mutate({ commissionBp: bp })}>
          Сохранить
        </Button>
        <span className="min-w-0 basis-full text-[12px] leading-snug text-[var(--text-faint)]">
          Цена на Розетке покрывает комиссию: после неё остаётся цена сайта (плюс доплата товара во вкладке «Товары»). 1000 ₴ при
          10,8 % → 1122 ₴. Ставку своей категории смотрите в кабинете Розетки.
        </span>
      </div>
    </div>
  );
}

function CredentialsForm({ account }: { account: RozetkaAccount }) {
  const connect = useConnectRozetka();
  const [username, setUsername] = useState(account.username ?? "");
  const [password, setPassword] = useState("");
  const ready = username.trim() !== "" && password !== "" && account.masterKeySet;

  return (
    <form
      className="panel flex min-w-0 flex-col gap-3 p-4"
      onSubmit={(e) => {
        e.preventDefault();
        if (ready) connect.mutate({ username: username.trim(), password }, { onSuccess: () => setPassword("") });
      }}
    >
      <span className="section-title !text-[14px] text-[var(--ink)]">{account.connected ? "Войти заново" : "Подключить кабинет продавца"}</span>
      <div className="grid gap-3 sm:grid-cols-2">
        <Input label="Логин" autoComplete="off" value={username} onChange={(e) => setUsername(e.target.value)} />
        <Input
          label="Пароль"
          type="password"
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
        />
      </div>
      <p className="text-[12px] leading-snug text-[var(--text-faint)]">
        Пароль сначала проверяется на Розетке и только потом сохраняется — зашифрованным. Показать его обратно нельзя.
      </p>
      <div>
        <Button type="submit" variant="accent" icon={<KeyRound className="h-4 w-4" />} disabled={!ready} loading={connect.isPending}>
          {account.connected ? "Войти заново" : "Подключить"}
        </Button>
      </div>
    </form>
  );
}
