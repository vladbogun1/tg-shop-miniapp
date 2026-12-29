"use client";

import { Mail, Send } from "lucide-react";
import { useState, type ReactNode } from "react";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { Badge } from "@/components/ui/Badge";
import { PanelHeader } from "@/components/ui/PanelHeader";
import { QueryState } from "@/components/ui/QueryState";
import { useIsSuperAdmin } from "@/features/staff";
import { formatIsoOrNull } from "@/lib/format-iso";
import type { MailStatus } from "../api";
import { RELAYS, spareWay } from "../model/relays";
import { useMailDisconnect, useMailQuery, useMailTest } from "../queries";
import { MailAccountForm } from "./MailAccountForm";
import { RelayBlock } from "./RelayBlock";

/** Почта магазина: без неё заказ без входа не включить — письмо для такого покупателя единственная связь. */
export function MailPanel() {
  const q = useMailQuery();
  const owner = useIsSuperAdmin() === true;
  return (
    <section className="panel min-w-0 p-5">
      <PanelHeader icon={Mail} title="Почта магазина" description="С неё уходят статусы, чеки и ссылки на заказ." />
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
        {q.data && (q.data.configured ? <Connected s={q.data} owner={owner} /> : <NotConnected broken={q.data.broken} owner={owner} />)}
      </QueryState>
    </section>
  );
}

function NotConnected({ broken, owner }: { broken: boolean; owner: boolean }) {
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <p className="text-[13px] leading-snug text-[var(--warn)]">
        {broken
          ? "Сохранённый пароль на этом сервере не читается, письма не уходят. Впишите почту и пароль заново."
          : "Почта не подключена, поэтому «Заказ без входа» включить нельзя."}
      </p>
      {owner ? <MailAccountForm initialAddress="" clearButton={broken ? <DisconnectButton /> : undefined} /> : <p className="text-[13px] text-[var(--text-muted)]">Подключить почту может только главный админ.</p>}
    </div>
  );
}

function Connected({ s, owner }: { s: MailStatus; owner: boolean }) {
  const [editing, setEditing] = useState(false);
  const test = useMailTest();
  return (
    <>
      <dl className="mb-4 grid min-w-0 gap-3 text-[13px] sm:grid-cols-2">
        <Fact label="Почта магазина">{s.from}</Fact>
        <Fact label="Последнее письмо">{formatIsoOrNull(s.lastSentAt) ?? "ещё не было"}</Fact>
        <Fact label="В очереди">{s.waiting}</Fact>
        <Fact label="Не дошло за 7 дней">{s.failed > 0 ? <Badge tone="danger">{s.failed}</Badge> : 0}</Fact>
      </dl>
      {s.lastError && <p className="mb-4 break-words text-[12px] text-[var(--danger-ink)]">Последняя ошибка: {s.lastError}</p>}
      {editing ? (
        <MailAccountForm initialAddress={s.from ?? ""} onClose={() => setEditing(false)} />
      ) : (
        <div className="flex flex-wrap gap-2">
          <Button variant="surface" loading={test.isPending} icon={<Send className="h-4 w-4" />} onClick={() => test.mutate({})}>
            Отправить тестовое письмо
          </Button>
          {owner && (
            <Button variant="surface" onClick={() => setEditing(true)}>
              Сменить почту или пароль
            </Button>
          )}
          {owner && s.source === "ADMIN" && <DisconnectButton />}
        </div>
      )}
      {RELAYS.map((relay) => (
        <RelayBlock
          key={relay}
          relay={relay}
          status={s.relays.find((r) => r.relay === relay) ?? null}
          mailbox={s.from ?? ""}
          spare={spareWay(relay, s.relays)}
          owner={owner}
        />
      ))}
    </>
  );
}

function DisconnectButton() {
  const confirm = useConfirm();
  const remove = useMailDisconnect();
  const ask = async () => {
    const ok = await confirm({
      title: "Отключить почту?",
      message: "Покупатели, которые заказали без Telegram, перестанут получать статусы, чеки и ссылки на заказ (если на сервере не задана запасная почта).",
      confirmLabel: "Отключить",
      danger: true,
    });
    if (ok) remove.mutate();
  };
  return (
    <Button variant="danger" loading={remove.isPending} onClick={ask}>
      Отключить
    </Button>
  );
}

function Fact({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="field-label !text-[11px] !text-[var(--text-faint)]">{label}</dt>
      <dd className="mt-0.5 min-w-0 break-words text-[var(--text)]">{children}</dd>
    </div>
  );
}
