"use client";

/** Одна ссылка (route "/ads/<код>"): адрес, вывод, воронка по шагам, расход по дням и заказы, которые она принесла. */
import { ArrowLeft, Pencil, Plus } from "lucide-react";
import Link from "next/link";
import { useState, type ReactNode } from "react";
import { Button } from "@shop/ui/admin-button";
import { PageHeader } from "@/components/layout/PageHeader";
import { EmptyState } from "@/components/ui/EmptyState";
import { QueryState } from "@/components/ui/QueryState";
import { useProductsByIds } from "@/features/product";
import { opensMiniApp, PLACEMENT } from "../model/placement";
import type { AdPeriod } from "../model/period";
import type { AdLink, AdRow } from "../model/types";
import { verdictOf } from "../model/verdict";
import { useAdLinks, useAdMoney, useAdReport } from "../queries";
import { AdOrders } from "./AdOrders";
import { MoneyFigures, targetProblem, VerdictBadge, Warning } from "./bits";
import { FunnelSteps } from "./FunnelSteps";
import { LinkBox } from "./LinkBox";
import { PeriodBar } from "./PeriodBar";
import { RenameModal } from "./RenameModal";
import { SpendDays } from "./SpendDays";
import { SpendModal } from "./SpendModal";
import { useAdsPeriod } from "./use-ads-period";

function Panel({ title, action, children }: { title: string; action?: ReactNode; children: ReactNode }) {
  return (
    <section className="panel min-w-0 p-4">
      <div className="mb-3 flex min-w-0 flex-wrap items-center justify-between gap-2">
        <h2 className="font-display text-[14px] font-bold uppercase tracking-[0.04em] text-[var(--ink)]">{title}</h2>
        {action}
      </div>
      {children}
    </section>
  );
}

const where = (l: AdLink) => (l.system ? "Переходы из TikTok по ссылкам без нашей метки" : [PLACEMENT[l.placement].label, l.targetTitle ?? l.targetQuery].filter(Boolean).join(" · "));

function Details({ link, row, period, onOpenOrder }: { link: AdLink; row: AdRow; period: AdPeriod; onOpenOrder: (id: string) => void }) {
  const moneyQ = useAdMoney(period);
  const [spend, setSpend] = useState<{ date?: string } | null>(null);
  const product = useProductsByIds(link.target === "PRODUCT" && link.targetId ? [link.targetId] : []).data?.[0];
  const m = moneyQ.data?.rows.find((r) => r.code === link.code) ?? null;
  const verdict = verdictOf({ row, money: m, paid: PLACEMENT[link.placement].paid });
  const problem = targetProblem(link, product);
  return (
    <div className="grid min-w-0 items-start gap-4 lg:grid-cols-2">
      <div className="flex min-w-0 flex-col gap-4">
        <Panel title="Итог" action={<VerdictBadge verdict={verdict} />}>
          <p className="text-[14px] leading-snug text-[var(--text)]">{verdict.text}</p>
          {problem && <div className="mt-2"><Warning text={problem} /></div>}
          {m && <div className="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4"><MoneyFigures m={m} /></div>}
        </Panel>
        <Panel title="От перехода до покупки">
          <FunnelSteps row={row} miniApp={opensMiniApp(link.placement)} />
        </Panel>
        {!link.system && (
          <Panel title="Ссылка">
            <LinkBox link={link} />
          </Panel>
        )}
      </div>
      <div className="flex min-w-0 flex-col gap-4">
        {moneyQ.finance && (
          <Panel title="Расход по дням" action={<Button size="sm" icon={<Plus className="h-4 w-4" />} onClick={() => setSpend({})}>Внести</Button>}>
            <SpendDays code={link.code} days={(moneyQ.data?.spend ?? []).filter((s) => s.code === link.code)} onEdit={(date) => setSpend({ date })} />
          </Panel>
        )}
        <Panel title="Заказы">
          <AdOrders code={link.code} period={period} onOpen={onOpenOrder} />
        </Panel>
      </div>
      {spend && <SpendModal link={link} initialDate={spend.date} onClose={() => setSpend(null)} />}
    </div>
  );
}

export function AdLinkScreen({ code, renderOrderDrawer }: { code: string; renderOrderDrawer: (orderId: string | null, onClose: () => void) => ReactNode }) {
  const [period, setPeriod] = useAdsPeriod();
  const linksQ = useAdLinks();
  const reportQ = useAdReport(period);
  const [orderId, setOrderId] = useState<string | null>(null);
  const [renaming, setRenaming] = useState(false);
  const link = linksQ.data?.find((l) => l.code === code);
  const row = reportQ.data?.rows.find((r) => r.code === code);

  return (
    <div className="mx-auto min-w-0 max-w-[1200px]">
      <Link href="/ads" className="focusable mb-3 inline-flex min-h-[40px] items-center gap-2 text-[13px] font-semibold text-[var(--text-muted)] hover:text-[var(--accent-hi)]">
        <ArrowLeft className="h-4 w-4" />
        Вся реклама
      </Link>
      <QueryState
        isLoading={linksQ.isLoading || reportQ.isLoading}
        isError={linksQ.isError || reportQ.isError}
        error={linksQ.error ?? reportQ.error}
        refetch={() => Promise.all([linksQ.refetch(), reportQ.refetch()])}
      >
        {link && row ? (
          <>
            {/* На телефоне PageHeader название не показывает (там оно в верхней полосе), а здесь оно и есть главное. */}
            <p className="mb-1 break-words text-[18px] font-bold leading-snug text-[var(--ink)] lg:hidden">{link.name}</p>
            <PageHeader
              title={link.name}
              subtitle={where(link)}
              actions={link.system ? undefined : <Button icon={<Pencil className="h-4 w-4" />} onClick={() => setRenaming(true)}>Переименовать</Button>}
            />
            <div className="mb-4">
              <PeriodBar value={period} onChange={setPeriod} />
            </div>
            <Details link={link} row={row} period={period} onOpenOrder={setOrderId} />
            {renaming && <RenameModal link={link} onClose={() => setRenaming(false)} />}
          </>
        ) : (
          <EmptyState title="Такой ссылки нет" description="Возможно, адрес скопирован не полностью. Откройте её из списка рекламы." />
        )}
      </QueryState>
      {renderOrderDrawer(orderId, () => setOrderId(null))}
    </div>
  );
}
