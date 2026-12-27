"use client";

import { Send } from "lucide-react";
import { Button } from "@shop/ui/primitives";
import { useGuestT } from "@/i18n/guest-order";

/** Above the form of a customer who has not signed in: how it works without Telegram and what signing in adds. */
export function GuestNotice({ onSignIn }: { onSignIn: () => void }) {
  const t = useGuestT();
  return (
    <section className="nb mt-6 flex flex-col gap-4 p-5 lg:flex-row lg:items-center lg:justify-between lg:gap-8">
      <div className="min-w-0 max-w-3xl">
        <h2 className="font-display text-[16px] font-bold uppercase tracking-[.06em] text-[var(--ink)]">{t("guest.notice.title")}</h2>
        <p className="mt-1.5 text-[14px] font-medium text-[var(--muted)]">{t("guest.notice.text")}</p>
        <p className="mt-2 text-[14px] font-medium text-[var(--ink)]">{t("guest.notice.login")}</p>
      </div>
      <Button type="button" variant="surface" wrap className="shrink-0 self-start lg:self-center" icon={<Send className="h-4 w-4" strokeWidth={2.25} />} onClick={onSignIn}>
        {t("guest.notice.loginButton")}
      </Button>
    </section>
  );
}
