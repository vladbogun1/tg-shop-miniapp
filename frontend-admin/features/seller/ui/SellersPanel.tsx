"use client";

/** «Настройки → ФОПы»: сколько денег прошло через каждого, лимит года, касса и правило для новых заказов. */
import { Scale } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { PanelHeader } from "@/components/ui/PanelHeader";
import { QueryState } from "@/components/ui/QueryState";
import { useCashiers, useSellersOverview } from "../queries";
import { RuleCard } from "./RuleCard";
import { SellerCard } from "./SellerCard";

export function SellersPanel() {
  const q = useSellersOverview();
  const cashiers = useCashiers();
  const data = q.data;
  return (
    <div className="flex min-w-0 flex-col gap-6">
      <section className="panel min-w-0 p-3 sm:p-5" aria-label="Обороты ФОПов">
        <PanelHeader
          icon={Scale}
          title={data ? `Обороты за ${data.year} год` : "Обороты"}
          description="Полученные деньги за вычетом возвратов. Если ФОП продаёт ещё где-то, впишите тот доход в «Лимит и доля»."
        />
        <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
          <ul className="flex min-w-0 flex-col gap-3">
            {data?.sellers.map((s) => (
              <SellerCard key={s.id} seller={s} all={data.sellers} split={data.rule === "TURNOVER"} cashiers={cashiers.data ?? []} />
            ))}
          </ul>
        </QueryState>
        {cashiers.isError && (
          <p role="alert" className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1 text-[13px] text-[var(--danger-ink)]">
            Не удалось загрузить кассы.
            <Button size="sm" variant="ghost" onClick={() => void cashiers.refetch()}>
              Повторить
            </Button>
          </p>
        )}
        <p className="mt-3 text-[12.5px] leading-snug text-[var(--text-faint)]">ФОП появляется здесь вместе с кабинетом Новой Почты: «Настройки» → «Доставка» → «ТТН и отправитель».</p>
      </section>
      {/* key: сохранённое правило заново заполняет форму. */}
      {data && <RuleCard key={`${data.rule}:${data.reserveMinor}`} data={data} />}
    </div>
  );
}
