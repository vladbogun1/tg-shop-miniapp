"use client";

/** The list itself; when it is read and refreshed — Receipts. */
import { Download, ExternalLink, ReceiptText } from "lucide-react";
import { type Receipt, type ReceiptStatus } from "@shop/core/receipts";
import { buttonClass } from "@shop/ui/button-styles";
import { tint } from "@shop/ui/tint";
import { useI18n } from "@/i18n/context";
import { useFmt } from "@/lib/use-fmt";

const CHIP: Record<ReceiptStatus, string> = {
  PENDING: "var(--warn)",
  READY: "var(--ok)",
  FAILED: "var(--danger)",
};

export function ReceiptList({ list, currency }: { list: Receipt[]; currency: string }) {
  const { t } = useI18n();
  const fmt = useFmt();
  const meta = (r: Receipt) =>
    [r.amountMinor != null ? fmt.money(r.amountMinor, currency) : null, r.createdAt ? fmt.dateTime(r.createdAt) : null]
      .filter(Boolean)
      .join(" · ");
  return (
    <section className="nb p-5" aria-live="polite">
      <h3 className="eyebrow mb-3 flex items-center gap-2 text-[11px]">
        <ReceiptText className="h-4 w-4 text-[var(--accent)]" strokeWidth={2.25} /> {t("receipts.title")}
      </h3>
      <ul className="flex flex-col divide-y divide-[var(--line)]">
        {list.map((r) => (
          <li key={r.key} className="flex flex-col gap-2 py-3 first:pt-0 last:pb-0 sm:flex-row sm:items-center sm:justify-between">
            <div className="min-w-0">
              <p className="flex flex-wrap items-center gap-2 text-[14px] font-semibold text-[var(--ink)]">
                {t(`receipts.kind.${r.kind}`)}
                <StatusChip status={r.status} />
              </p>
              {meta(r) && <p className="mt-0.5 text-[12px] font-medium text-[var(--muted)]">{meta(r)}</p>}
              {r.status !== "READY" && (
                <p className="mt-0.5 text-[12px] font-medium text-[var(--muted)]">
                  {/* statusText is monobank's own wording (Ukrainian/English) — the customer gets ours. */}
                  {r.status === "PENDING" ? t("receipts.pendingHint") : t("receipts.failedHint")}
                </p>
              )}
            </div>
            {(r.downloadUrl || r.taxUrl) && (
              <div className="flex shrink-0 flex-wrap gap-2">
                {r.downloadUrl && (
                  <a href={r.downloadUrl} download className={buttonClass("site", "surface", "sm")}>
                    <Download className="h-4 w-4" strokeWidth={2.25} />
                    <span className="truncate">{t("receipts.download")}</span>
                  </a>
                )}
                {r.taxUrl && (
                  <a href={r.taxUrl} target="_blank" rel="noopener noreferrer" className={buttonClass("site", "ghost", "sm")}>
                    <ExternalLink className="h-4 w-4" strokeWidth={2.25} />
                    <span className="truncate">{t("receipts.tax")}</span>
                  </a>
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}

function StatusChip({ status }: { status: ReceiptStatus }) {
  const { t } = useI18n();
  const c = CHIP[status];
  return (
    <span
      className="rounded-full px-2 py-0.5 text-[11px] font-bold uppercase tracking-[.06em]"
      style={{ color: c, background: tint(c, 14) }}
    >
      {t(`receipts.status.${status}`)}
    </span>
  );
}
