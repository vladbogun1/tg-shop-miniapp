"use client";

import { Mail, Send } from "lucide-react";
import type { ReactNode } from "react";
import { Button } from "@shop/ui/admin-button";
import { Badge } from "@/components/ui/Badge";
import { PanelHeader } from "@/components/ui/PanelHeader";
import { QueryState } from "@/components/ui/QueryState";
import { formatIsoOrNull } from "@/lib/format-iso";
import { useMailQuery, useMailTest } from "../queries";

/** Почта магазина: без неё заказ без входа не включить — письмо для такого покупателя единственная связь. */
export function MailPanel() {
  const q = useMailQuery();
  const test = useMailTest();
  const s = q.data;
  return (
    <section className="panel min-w-0 p-5">
      <PanelHeader icon={Mail} title="Почта магазина" description="С неё уходят статусы, чеки и ссылки на заказ. Пароль хранится на сервере." />
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
        {s && !s.configured && (
          <p className="text-[13px] leading-snug text-[var(--warn)]">
            Почта не настроена, поэтому «Заказ без входа» включить нельзя. На сервере нужны MAIL_USERNAME и MAIL_APP_PASSWORD (пароль приложения Google).
          </p>
        )}
        {s?.configured && (
          <>
            <dl className="mb-4 grid min-w-0 gap-3 text-[13px] sm:grid-cols-2">
              <Fact label="Отправитель">{s.from}</Fact>
              <Fact label="Последнее письмо">{formatIsoOrNull(s.lastSentAt) ?? "ещё не было"}</Fact>
              <Fact label="В очереди">{s.waiting}</Fact>
              <Fact label="Не дошло за 7 дней">{s.failed > 0 ? <Badge tone="danger">{s.failed}</Badge> : 0}</Fact>
            </dl>
            {s.lastError && <p className="mb-4 break-words text-[12px] text-[var(--danger-ink)]">Последняя ошибка: {s.lastError}</p>}
            <Button variant="surface" loading={test.isPending} icon={<Send className="h-4 w-4" />} onClick={() => test.mutate()}>
              Отправить тестовое письмо
            </Button>
          </>
        )}
      </QueryState>
    </section>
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
