"use client";

/**
 * «Кабинеты Новой Почты»: один создаёт новые ТТН, остальные доводят до конца свои посылки. Ниже — коробки
 * (настройка «Коробки» на вкладке «Коробки и вес») только для чтения.
 */
import { useState } from "react";
import { Plus, Warehouse } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { Badge } from "@/components/ui/Badge";
import { PanelHeader } from "@/components/ui/PanelHeader";
import { QueryState } from "@/components/ui/QueryState";
import { useIsSuperAdmin } from "@/features/staff";
import { useNpAccounts } from "../../account-queries";
import type { NpAccounts } from "../../model/types";
import { AccountCard } from "./AccountCard";
import { AddAccountModal } from "./AccountModals";
import { BoxPresetsList } from "./BoxPresetsList";

export function NpAccountsPanel({ title }: { title: string }) {
  const q = useNpAccounts();
  return (
    <div className="min-w-0">
      <PanelHeader icon={Warehouse} title={title} description="Один кабинет создаёт новые ТТН. Уже созданные остаются в своём кабинете: там их меняют, печатают и отслеживают." />
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
        <div className="flex min-w-0 flex-col gap-4">
          {q.data && <AccountList data={q.data} />}
          <BoxPresetsList />
        </div>
      </QueryState>
    </div>
  );
}

function AccountList({ data }: { data: NpAccounts }) {
  const superAdmin = useIsSuperAdmin() === true;
  const [adding, setAdding] = useState(false);
  const creating = data.accounts.find((a) => a.creating);
  return (
    <>
      {data.dryRun && (
        <div>
          <Badge tone="warn">Тестовый режим — ТТН не уходят в НП</Badge>
        </div>
      )}
      <ul className="flex min-w-0 flex-col gap-3" aria-label="Кабинеты Новой Почты">
        {data.accounts.map((a) => (
          <AccountCard key={a.id} account={a} creating={creating} only={data.accounts.length === 1} superAdmin={superAdmin} />
        ))}
      </ul>
      {superAdmin ? (
        <Button variant="surface" className="self-start max-sm:w-full" icon={<Plus className="h-4 w-4" />} onClick={() => setAdding(true)}>
          Добавить кабинет
        </Button>
      ) : (
        <p className="text-[12.5px] text-[var(--text-faint)]">Добавляет кабинеты и меняет ключи главный админ.</p>
      )}
      {adding && <AddAccountModal onClose={() => setAdding(false)} />}
    </>
  );
}
