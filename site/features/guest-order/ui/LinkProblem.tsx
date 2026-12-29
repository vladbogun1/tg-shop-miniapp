"use client";

import { MailOpen } from "lucide-react";
import { useGuestT } from "@/i18n/guest-order";
import { SELLER } from "@/lib/config";

/**
 * The order does not open here. `closed` — this browser has no key and there is no link (back from the bank in
 * another browser, a cleared cookie); `stale` — the link was replaced by a newer letter.
 */
export function LinkProblem({ kind }: { kind: "closed" | "stale" }) {
  const t = useGuestT();
  return (
    <div className="nb hud-frame mx-auto flex max-w-[560px] flex-col items-start gap-3 p-6">
      <MailOpen className="h-8 w-8 text-[var(--accent)]" strokeWidth={2} />
      <h1 className="font-display text-[22px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)]">
        {t(kind === "stale" ? "guest.stale.title" : "guest.closed.title")}
      </h1>
      <p className="text-[14px] font-medium text-[var(--muted)]">{t(kind === "stale" ? "guest.stale.text" : "guest.closed.text")}</p>
      <p className="mt-2 text-[14px] font-medium text-[var(--muted)]">{t("guest.help")}</p>
      <ul className="flex flex-col text-[15px] font-semibold text-[var(--ink)]">
        <li>
          <a href={`tel:${SELLER.phone}`} className="link-ink inline-flex min-h-11 items-center">
            {SELLER.phoneDisplay}
          </a>
        </li>
        <li>
          <a href={`mailto:${SELLER.email}`} className="link-ink inline-flex min-h-11 items-center break-all">
            {SELLER.email}
          </a>
        </li>
      </ul>
    </div>
  );
}
