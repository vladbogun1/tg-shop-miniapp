"use client";

import { useState } from "react";
import { PageHeader } from "@/components/layout/PageHeader";
import { QueryState } from "@/components/ui/QueryState";
import { Tabs } from "@/components/ui/Tabs";
import { useRozetkaAccount } from "../queries";
import { AccountTab } from "./AccountTab";
import { ListingsTab } from "./ListingsTab";
import { OrdersTab } from "./OrdersTab";

type Tab = "account" | "listings" | "orders";

/** Страница «Розетка» (/rozetka): кабинет продавца, привязка товаров и журнал заказов (пока теневой). */
export function RozetkaScreen() {
  const q = useRozetkaAccount();
  const [tab, setTab] = useState<Tab>("account");
  const account = q.data;
  return (
    <div className="min-w-0">
      <PageHeader
        title="Розетка"
        subtitle="Отдельный магазин на Розетке с общим складом. Сейчас — только чтение: на Розетке ничего не меняется."
      />
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
        {account && (
          <div className="flex min-w-0 flex-col gap-4">
            <Tabs
              items={[
                { value: "account", label: "Кабинет" },
                { value: "listings", label: "Товары" },
                { value: "orders", label: "Заказы", count: account.conflicts || undefined },
              ]}
              value={tab}
              onChange={setTab}
            />
            {tab === "account" && <AccountTab account={account} />}
            {tab === "listings" && <ListingsTab connected={account.connected} />}
            {tab === "orders" && <OrdersTab conflicts={account.conflicts} />}
          </div>
        )}
      </QueryState>
    </div>
  );
}
