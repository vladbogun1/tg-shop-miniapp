"use client";

/**
 * «Порівняння» on the website: a large centered modal on desktop, a full-screen sheet on phones.
 * Opened from the header button, the toast after adding, the product page and a shared link
 * (`?compare=slug1,slug2` on any page — the products are added and the modal opens).
 *
 * Data: the whole public catalog in light items (`all=1&view=card`, the same request the catalog
 * pages make) + the schema, loaded only when the modal opens; the stored ids are matched against
 * it, so prices and stock are always current and products that left the catalog drop out.
 */
import { useQuery } from "@tanstack/react-query";
import { catalogKeys } from "@shop/customer/catalog/keys";
import { STALE_TIME } from "@shop/core/query";
import { AnimatePresence, m } from "framer-motion";
import { Link2, Loader2, Scale, Trash2, X } from "lucide-react";
import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { compareGroupOf } from "@shop/core/compare";
import { useCompareView, type CompareT } from "@shop/customer/compare/use-compare-view";
import { noFadeFlash } from "@shop/ui/motion";
import { type StorefrontProduct } from "@shop/core/site";
import { useI18n } from "@/i18n/context";
import { api } from "@/lib/api";
import { trackCompare } from "@/lib/analytics";
import { useCompare } from "@/features/compare";
import { copyText } from "@shop/ui/copy-text";
import { useEscape, useScrollLock } from "@/lib/hooks";
import { useFmt } from "@/lib/use-fmt";
import { stockOf } from "@shop/customer/catalog/model/stock";
import { toast } from "@shop/ui/toast";
import { CompareTable } from "./CompareTable";


const inStockOf = (p: StorefrontProduct) => stockOf(p, null) > 0;

export function CompareModal() {
  const open = useCompare((s) => s.open);
  const close = useCompare((s) => s.closeScreen);
  useScrollLock(open);
  useEscape(open, close);
  useSharedLink();

  return (
    <AnimatePresence>
      {open && (
        <>
          <m.div
            key="cmp-backdrop"
            {...noFadeFlash}
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            onClick={close}
            className="fixed inset-0 z-[70] bg-black/70 backdrop-blur-[6px]"
            aria-hidden
          />
          <m.div
            key="cmp-panel"
            role="dialog"
            aria-modal="true"
            aria-labelledby="cmp-title"
            initial={{ opacity: 0, y: 40 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: 40 }}
            transition={{ type: "spring", stiffness: 380, damping: 36 }}
            className="fixed inset-0 z-[70] flex flex-col overflow-hidden bg-[var(--bg)] md:inset-x-6 md:inset-y-[4vh] md:mx-auto md:max-w-[1240px] md:rounded-[16px] md:border md:border-[var(--line-strong)] md:shadow-[0_40px_120px_-30px_rgba(0,0,0,.9)]"
          >
            <Body onClose={close} />
          </m.div>
        </>
      )}
    </AnimatePresence>
  );
}

type TFn = ReturnType<typeof useI18n>["t"];
type CompareView = ReturnType<typeof useCompareView>;
type Group = CompareView["group"];
type Groups = CompareView["groups"];

function HeaderTop({
  t,
  total,
  fetching,
  group,
  onShare,
  onClose,
}: {
  t: TFn;
  total: number;
  fetching: boolean;
  group: Group;
  onShare: () => void;
  onClose: () => void;
}) {
  return (
    <div className="flex items-center gap-2 px-4 py-3">
      <Scale className="h-5 w-5 shrink-0 text-[var(--accent)]" strokeWidth={2.25} />
      <h2 id="cmp-title" className="min-w-0 flex-1 truncate font-display text-[20px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)]">
        {t("compare.title")}
        {total > 0 && <span className="ml-2 text-[14px] font-medium text-[var(--muted)]">{total}</span>}
      </h2>
      {fetching && <Loader2 className="h-4 w-4 animate-spin text-[var(--muted)]" aria-hidden />}
      {group && group.items.length > 1 && (
        <button
          type="button"
          onClick={onShare}
          className="tap hidden h-11 items-center gap-2 rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] px-3.5 font-display text-[12px] font-semibold uppercase tracking-[.08em] text-[var(--ink)] transition-colors hover:border-[var(--line-strong)] sm:inline-flex"
        >
          <Link2 className="h-4 w-4" strokeWidth={2.25} />
          {t("compare.share")}
        </button>
      )}
      <button
        type="button"
        autoFocus
        onClick={onClose}
        aria-label={t("common.close")}
        className="tap grid h-11 w-11 shrink-0 place-items-center rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] text-[var(--ink)] transition-colors hover:border-[var(--line-strong)]"
      >
        <X className="h-5 w-5" strokeWidth={2.25} />
      </button>
    </div>
  );
}

function GroupTabs({ t, groups, group, setActive }: { t: TFn; groups: Groups; group: Group; setActive: (key: string) => void }) {
  return (
    <div className="no-scrollbar -mx-4 flex w-[calc(100%+2rem)] gap-2 overflow-x-auto px-4 sm:mx-0 sm:w-auto sm:flex-1 sm:px-0" role="tablist">
      {groups.map((g) => {
        const on = g.key === group?.key;
        return (
          <button
            key={g.key}
            type="button"
            role="tab"
            aria-selected={on}
            onClick={() => setActive(g.key)}
            className={`tap inline-flex min-h-[38px] shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full border px-3.5 font-display text-[13px] font-semibold transition-colors ${
              on
                ? "border-[var(--accent)] bg-[var(--accent-soft)] text-[var(--accent-hi)]"
                : "border-[var(--line-strong)] bg-[var(--surface-2)] text-[var(--ink)] hover:border-[rgba(255,255,255,.3)]"
            }`}
          >
            {g.category?.name ?? t("compare.other")}
            <span className={on ? "text-[var(--accent-hi)]" : "text-[var(--muted)]"}>{g.items.length}</span>
          </button>
        );
      })}
    </div>
  );
}

function GroupBar({
  t,
  groups,
  group,
  setActive,
  onlyDiff,
  toggleDiff,
  removeGroup,
}: {
  t: TFn;
  groups: Groups;
  group: Group;
  setActive: (key: string) => void;
  onlyDiff: boolean;
  toggleDiff: () => void;
  removeGroup: (key: string) => void;
}) {
  if (groups.length === 0) return null;
  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-2 px-4 pb-3">
      {groups.length > 1 && <GroupTabs t={t} groups={groups} group={group} setActive={setActive} />}
      <div className="ml-auto flex items-center gap-1">
        {group && group.items.length > 1 && <DiffSwitch on={onlyDiff} onToggle={toggleDiff} label={t("compare.onlyDiff")} />}
        {group && <ClearButton count={group.items.length} onClear={() => removeGroup(group.key)} />}
      </div>
    </div>
  );
}

function Body({ onClose }: { onClose: () => void }) {
  const { t, locale, href } = useI18n();
  const fmt = useFmt();
  const entries = useCompare((s) => s.entries);
  const remove = useCompare((s) => s.remove);
  const removeGroup = useCompare((s) => s.removeGroup);

  const products = useQuery({ queryKey: catalogKeys.compareCards(locale), queryFn: () => api.allCards(), staleTime: STALE_TIME.minute });
  const schema = useQuery({ queryKey: catalogKeys.schemaOnSite(locale), queryFn: () => api.catalogSchema(), staleTime: STALE_TIME.static });

  useEffect(() => {
    trackCompare("compare_open", undefined, useCompare.getState().entries.length);
  }, []);

  const money = useCallback((p: StorefrontProduct) => fmt.money(p.priceMinor, p.currency), [fmt]);
  const { ready, group, setActive, groups, onlyDiff, toggleDiff, sections } = useCompareView({
    store: useCompare,
    products: products.data?.items,
    schema: schema.data,
    locale,
    t,
    money,
    inStock: inStockOf,
  });

  const total = entries.length;
  const addMoreHref = group?.category ? href(`/catalog/${group.category.slug}`) : href("/catalog");

  const share = async () => {
    if (!group) return;
    const url = new URL(window.location.href);
    url.search = "";
    url.hash = "";
    url.searchParams.set("compare", group.items.map((p) => p.slug).join(","));
    if (await copyText(url.toString())) toast.success(t("compare.linkCopied"));
    else toast.error(t("common.copyFailed"));
  };

  return (
    <>
      <header className="shrink-0 border-b border-[var(--line)] bg-[var(--surface)] pt-[env(safe-area-inset-top)]">
        <HeaderTop t={t} total={total} fetching={products.isFetching || schema.isFetching} group={group} onShare={share} onClose={onClose} />
        <GroupBar t={t} groups={groups} group={group} setActive={setActive} onlyDiff={onlyDiff} toggleDiff={toggleDiff} removeGroup={removeGroup} />
      </header>

      {!ready ? (
        <NotReady
          t={t}
          failed={products.isError || schema.isError}
          onRetry={() => {
            void products.refetch();
            void schema.refetch();
          }}
        />
      ) : !group ? (
        <Empty onClose={onClose} />
      ) : (
        <>
          {group.items.length > 2 && (
            <p className="shrink-0 border-b border-[var(--line)] px-4 py-1.5 text-center text-[11.5px] text-[var(--muted)] sm:hidden">
              {t("compare.swipeHint", { n: group.items.length })} →
            </p>
          )}
          <CompareTable
            key={group.key}
            products={group.items}
            sections={sections}
            onRemove={remove}
            addMoreHref={addMoreHref}
            onNavigate={onClose}
            emptyNote={onlyDiff && group.items.length > 1 && sections.length === 0 ? t("compare.noDiff") : null}
          />
        </>
      )}
    </>
  );
}

/** Loading spinner, or the error with «Retry» while the catalog / schema are not ready. */
function NotReady({ t, failed, onRetry }: { t: TFn; failed: boolean; onRetry: () => void }) {
  return (
    <div className="grid flex-1 place-items-center p-8 text-[var(--muted)]">
      {failed ? (
        <div className="text-center">
          <p className="text-[14px]">{t("compare.error")}</p>
          <button
            type="button"
            onClick={onRetry}
            className="tap mt-3 rounded-[var(--r)] border border-[var(--line-strong)] px-4 py-2 font-display text-[13px] font-semibold uppercase"
          >
            {t("common.retry")}
          </button>
        </div>
      ) : (
        <Loader2 className="h-6 w-6 animate-spin" aria-label={t("common.loading")} />
      )}
    </div>
  );
}

function DiffSwitch({ on, onToggle, label }: { on: boolean; onToggle: () => void; label: string }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={on}
      onClick={onToggle}
      className="tap inline-flex min-h-[40px] items-center gap-2.5 rounded-[var(--r)] px-2.5 text-[13px] font-semibold text-[var(--ink)]"
    >
      <span
        aria-hidden
        className={`relative h-[22px] w-[38px] shrink-0 rounded-full border transition-colors ${
          on ? "border-[var(--accent)] bg-[var(--accent)]" : "border-[var(--line-strong)] bg-[var(--surface-3)]"
        }`}
      >
        <span
          className={`absolute top-[2px] h-4 w-4 rounded-full transition-[left,background-color] duration-200 ${on ? "left-[18px] bg-[var(--accent-ink)]" : "left-[2px] bg-[var(--muted)]"}`}
        />
      </span>
      {label}
    </button>
  );
}

/** Two-step «Очистити»: the first press asks, the second (within 3 s) clears the group. */
function ClearButton({ count, onClear }: { count: number; onClear: () => void }) {
  const { t } = useI18n();
  const [armed, setArmed] = useState(false);
  const timer = useRef<number>(0);
  useEffect(() => () => window.clearTimeout(timer.current), []);
  return (
    <button
      type="button"
      onClick={() => {
        if (armed) {
          window.clearTimeout(timer.current);
          setArmed(false);
          onClear();
          return;
        }
        setArmed(true);
        timer.current = window.setTimeout(() => setArmed(false), 3000);
      }}
      className={`tap inline-flex min-h-[40px] items-center gap-1.5 rounded-[var(--r)] px-2.5 text-[13px] font-semibold transition-colors ${
        armed ? "bg-[color-mix(in_srgb,var(--danger)_18%,transparent)] text-[var(--danger)]" : "text-[var(--muted)] hover:text-[var(--danger)]"
      }`}
    >
      <Trash2 className="h-4 w-4" strokeWidth={2.25} />
      {armed ? t("compare.clearConfirm", { n: count }) : t("compare.clearGroup")}
    </button>
  );
}

function Empty({ onClose }: { onClose: () => void }) {
  const { t, href } = useI18n();
  return (
    <div className="grid flex-1 place-items-center p-8">
      <div className="max-w-[360px] text-center">
        <span className="mx-auto grid h-16 w-16 place-items-center rounded-[var(--r-card)] border border-[var(--line-strong)] bg-[var(--surface-2)] text-[var(--accent)]">
          <Scale className="h-8 w-8" strokeWidth={2} />
        </span>
        <h3 className="mt-4 font-display text-[18px] font-extrabold uppercase text-[var(--ink)]">{t("compare.empty.title")}</h3>
        <p className="mt-2 text-[14px] leading-relaxed text-[var(--muted)]">{t("compare.empty.text")}</p>
        <a
          href={href("/catalog")}
          onClick={onClose}
          className="tap mt-5 inline-flex min-h-[44px] items-center rounded-[var(--r)] border border-[var(--accent)] bg-[var(--accent-soft)] px-5 font-display text-[13px] font-bold uppercase tracking-[.06em] text-[var(--accent-hi)]"
        >
          {t("common.toCatalog")}
        </a>
      </div>
    </div>
  );
}

/**
 * `?compare=slug1,slug2` on any page: once the catalog is known, those products are added to the
 * list and the comparison opens; the parameter is removed from the address right away so a reload
 * does not add them again.
 */
function readSharedSlugs(raw: string | null): string[] | null {
  if (!raw) return null;
  return raw.split(",").map((s) => s.trim()).filter(Boolean).slice(0, 12);
}

function useSharedLink() {
  // Адрес — из маршрутизатора (window.location при переходе внутри приложения в момент рендера ещё старый).
  const compare = useSearchParams().get("compare");
  const [slugs] = useState(() => readSharedSlugs(compare));
  const { locale } = useI18n();
  useEffect(() => {
    if (!slugs) return;
    const url = new URL(window.location.href);
    url.searchParams.delete("compare");
    window.history.replaceState(window.history.state, "", url.toString());
  }, [slugs]);
  const applied = useRef(false);
  // Когда оба ответа пришли, запросы выключаются: сравнение открыто по ссылке один раз.
  const [fetched, setFetched] = useState(false);

  const products = useQuery({ queryKey: catalogKeys.compareCards(locale), queryFn: () => api.allCards(), staleTime: STALE_TIME.minute, enabled: !!slugs && !fetched });
  const schema = useQuery({ queryKey: catalogKeys.schemaOnSite(locale), queryFn: () => api.catalogSchema(), staleTime: STALE_TIME.static, enabled: !!slugs && !fetched });
  if (products.data && schema.data && !fetched) setFetched(true);

  useEffect(() => {
    if (!slugs || applied.current || !products.data || !schema.data) return;
    applied.current = true;
    const st = useCompare.getState();
    let group: string | null = null;
    for (const slug of slugs) {
      const p = products.data.items.find((x) => x.slug === slug);
      if (!p) continue;
      group = compareGroupOf(schema.data, p.categoryId);
      st.add(p.id, group);
    }
    if (group) st.openScreen(group);
  }, [slugs, products.data, schema.data]);
}
