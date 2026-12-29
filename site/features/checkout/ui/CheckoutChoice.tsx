"use client";

import { Check, Mail, Send } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";
import { buttonClass } from "@shop/ui/button-styles";
import { useI18n } from "@/i18n/context";
import { useGuestT } from "@/i18n/guest-order";
import { checkoutLoginPath, GUEST_FORM_PATH } from "../model/entry";

/** The first screen of the checkout for a visitor who has not signed in: with Telegram or without it, then the form. */
export function CheckoutChoice() {
  const { href } = useI18n();
  const t = useGuestT();
  return (
    <div className="container-site flex min-h-[calc(100dvh-var(--header-h))] max-w-5xl flex-col pb-4 pt-6 sm:justify-center sm:py-10">
      <h1 className="text-balance text-center font-display text-[20px] font-extrabold uppercase leading-tight tracking-[.01em] text-[var(--ink)] sm:text-[38px] sm:tracking-[.02em]">
        {t("guest.choice.title")}
      </h1>
      <div className="mt-4 grid gap-3 sm:mt-10 sm:gap-4 md:grid-cols-2 md:gap-6">
        <Option
          href={checkoutLoginPath(href)}
          icon={<Send className="h-5 w-5 sm:h-6 sm:w-6" strokeWidth={2.25} />}
          title={t("guest.choice.telegram.title")}
          points={[t("guest.choice.telegram.1"), t("guest.choice.telegram.2"), t("guest.choice.telegram.3")]}
          button={t("guest.choice.telegram.button")}
        />
        <Option
          href={href(GUEST_FORM_PATH)}
          icon={<Mail className="h-5 w-5 sm:h-6 sm:w-6" strokeWidth={2.25} />}
          title={t("guest.choice.guest.title")}
          points={[t("guest.choice.guest.1"), t("guest.choice.guest.2"), t("guest.choice.guest.3")]}
          button={t("guest.choice.guest.button")}
        />
      </div>
    </div>
  );
}

/** The whole card is the link; both options look the same, so neither reads as the lesser one. */
function Option({ href, icon, title, points, button }: { href: string; icon: ReactNode; title: string; points: string[]; button: string }) {
  return (
    <Link href={href} aria-label={button} className="nb nb-press flex flex-col p-3.5 hover:border-[var(--accent)] sm:p-7">
      <span className="flex items-center gap-3">
        <span className="chamfer grid h-10 w-10 shrink-0 place-items-center bg-[var(--accent-soft)] text-[var(--accent-hi)] sm:h-12 sm:w-12">{icon}</span>
        <span className="min-w-0 font-display text-[17px] font-bold uppercase leading-tight tracking-[.04em] text-[var(--ink)] sm:text-[21px]">{title}</span>
      </span>
      <span className="mb-3 mt-2.5 flex flex-col gap-1 sm:mb-7 sm:mt-5 sm:gap-2.5">
        {points.map((point) => (
          <span key={point} className="flex items-start gap-2 text-[14px] font-medium leading-snug text-[var(--muted)] sm:text-[15px]">
            <Check className="mt-0.5 h-4 w-4 shrink-0 text-[var(--accent)]" strokeWidth={2.5} />
            {point}
          </span>
        ))}
      </span>
      <span className={`${buttonClass("site", "accent", "md", true)} mt-auto text-center`}>{button}</span>
    </Link>
  );
}
