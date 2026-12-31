"use client";

/**
 * «Реклама» (route "/ads"): генератор ссылок с метками и ответ на вопрос «окупается ли». Каждая ссылка — карточка:
 * вывод словами, переходы → продажи, деньги (только «Финансы»). Всё считается по дню перехода.
 */
import { Megaphone, Plus } from "lucide-react";
import { useMemo, useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { PageHeader } from "@/components/layout/PageHeader";
import { EmptyState } from "@/components/ui/EmptyState";
import { QueryState } from "@/components/ui/QueryState";
import { useProductsByIds } from "@/features/product";
import { copyOf, EMPTY_FORM, type LinkForm } from "../model/link-form";
import type { AdLink, AdMoney, AdRow } from "../model/types";
import { useAdLinks, useAdMoney, useAdReport } from "../queries";
import { AdsSummary } from "./AdsSummary";
import { LinkCard } from "./LinkCard";
import { LinkModal } from "./LinkModal";
import { PeriodBar } from "./PeriodBar";
import { SpendModal } from "./SpendModal";
import { TikTokStatus } from "./TikTokStatus";
import { useAdsPeriod } from "./use-ads-period";

const NO_VISITS: Omit<AdRow, "code"> = { clicks: 0, signedIn: 0, checkouts: 0, orders: 0, sales: 0 };

export function AdsScreen() {
  const [period, setPeriod] = useAdsPeriod();
  const linksQ = useAdLinks();
  const reportQ = useAdReport(period);
  const moneyQ = useAdMoney(period);
  const [form, setForm] = useState<LinkForm | null>(null);
  const [spendOf, setSpendOf] = useState<AdLink | null>(null);
  const [archive, setArchive] = useState(false);

  const links = useMemo(() => linksQ.data ?? [], [linksQ.data]);
  const productIds = useMemo(() => links.filter((l) => !l.archived && l.target === "PRODUCT" && l.targetId).map((l) => l.targetId as string), [links]);
  const products = useProductsByIds(productIds).data ?? [];
  const rowOf = (code: string): AdRow => reportQ.data?.rows.find((r) => r.code === code) ?? { code, ...NO_VISITS };
  const moneyOf = (code: string): AdMoney | null => moneyQ.data?.rows.find((r) => r.code === code) ?? null;

  const archived = links.filter((l) => l.archived);
  // Общая строка «без метки» нужна, только когда по ней что-то пришло или потрачено.
  const active = links.filter((l) => !l.archived && (!l.system || rowOf(l.code).clicks > 0 || moneyOf(l.code)?.spendMinor != null));
  const shown = [...active.filter((l) => !l.system), ...active.filter((l) => l.system), ...(archive ? archived : [])];

  return (
    <div className="mx-auto min-w-0 max-w-[1200px]">
      <PageHeader
        title="Реклама"
        subtitle="Своя ссылка на каждый ролик, и видно, какой приносит деньги"
        actions={
          <Button variant="accent" icon={<Plus className="h-4 w-4" />} onClick={() => setForm(EMPTY_FORM)}>
            Новая ссылка
          </Button>
        }
      />
      <div className="mb-4 flex min-w-0 flex-col gap-3">
        <PeriodBar value={period} onChange={setPeriod} />
        {reportQ.data && <TikTokStatus report={reportQ.data} />}
        {moneyQ.isError && <p className="text-[12.5px] text-[var(--danger-ink)]">Деньги не загрузились. Обновите страницу.</p>}
      </div>

      <QueryState
        isLoading={linksQ.isLoading || reportQ.isLoading}
        isError={linksQ.isError || reportQ.isError}
        error={linksQ.error ?? reportQ.error}
        refetch={() => Promise.all([linksQ.refetch(), reportQ.refetch()])}
        loadingLabel="Загрузка рекламы"
      >
        {links.length > 0 && <AdsSummary links={links} period={period} />}
        {shown.length === 0 ? (
          <EmptyState
            icon={Megaphone}
            title="Ссылок пока нет"
            description="Сделайте ссылку для ролика и вставьте её в TikTok. Здесь появятся переходы, заказы и окупаемость."
            action={
              <Button variant="accent" icon={<Plus className="h-4 w-4" />} onClick={() => setForm(EMPTY_FORM)}>
                Новая ссылка
              </Button>
            }
          />
        ) : (
          <div className="grid min-w-0 gap-3 lg:grid-cols-2">
            {shown.map((l) => (
              <LinkCard
                key={l.code}
                link={l}
                row={rowOf(l.code)}
                money={moneyOf(l.code)}
                product={products.find((p) => p.id === l.targetId)}
                onSpend={() => setSpendOf(l)}
                onRepeat={() => setForm(copyOf(l))}
              />
            ))}
          </div>
        )}
        {archived.length > 0 && (
          <Button variant="ghost" className="mt-3" aria-expanded={archive} onClick={() => setArchive((v) => !v)}>
            {archive ? "Скрыть архив" : `Архив: ${archived.length}`}
          </Button>
        )}
      </QueryState>

      {form && <LinkModal initial={form} onClose={() => setForm(null)} />}
      {spendOf && <SpendModal link={spendOf} onClose={() => setSpendOf(null)} />}
    </div>
  );
}
