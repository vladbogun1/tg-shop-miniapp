"use client";

import { Send } from "lucide-react";
import { Button } from "@shop/ui/primitives";
import { useGuestT } from "@/i18n/guest-order";

/** Above the form of a customer who chose to order without signing in: a short way to change their mind. */
export function GuestNotice({ onSignIn }: { onSignIn: () => void }) {
  const t = useGuestT();
  return (
    <section className="nb mt-6 flex flex-col gap-3 p-4 lg:flex-row lg:items-center lg:justify-between lg:gap-8">
      <p className="min-w-0 max-w-3xl pr-8 lg:pr-0 text-[14px] font-medium text-[var(--muted)]">{t("guest.notice.login")}</p>
      <Button type="button" variant="surface" size="sm" wrap className="shrink-0 self-start lg:self-center" icon={<Send className="h-4 w-4" strokeWidth={2.25} />} onClick={onSignIn}>
        {t("guest.notice.loginButton")}
      </Button>
    </section>
  );
}
