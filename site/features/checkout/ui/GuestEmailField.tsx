"use client";

import { emailSuggestion } from "@shop/customer/checkout/email";
import { Input } from "@shop/ui/primitives";
import { useGuestT } from "@/i18n/guest-order";

interface Props {
  value: string;
  onChange: (v: string) => void;
  ok: boolean;
  /** The submit was attempted: show validation. */
  touched: boolean;
}

/** The address a guest's letters go to: the only way back to the order, so a likely typo is offered a fix. */
export function GuestEmailField({ value, onChange, ok, touched }: Props) {
  const t = useGuestT();
  const bad = touched && !ok;
  const suggestion = emailSuggestion(value);
  return (
    <div className="sm:col-span-2">
      <Input
        label={t("guest.email.label")}
        type="email"
        inputMode="email"
        autoComplete="email"
        autoCapitalize="none"
        spellCheck={false}
        name="email"
        maxLength={254}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        status={bad ? "danger" : ok && !suggestion ? "ok" : undefined}
        hint={bad ? t("guest.email.error") : t("guest.email.hint")}
        aria-invalid={bad}
      />
      {suggestion && (
        <button
          type="button"
          onClick={() => onChange(suggestion)}
          className="mt-1 min-h-11 break-all text-left text-[13px] font-semibold text-[var(--warn)] underline underline-offset-2"
        >
          {t("guest.email.suggest", { email: suggestion })}
        </button>
      )}
    </div>
  );
}
