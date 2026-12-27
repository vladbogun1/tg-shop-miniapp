"use client";

import { Loader2, MailCheck, MailWarning } from "lucide-react";
import { useState, type FormEvent } from "react";
import type { GuestContact } from "@shop/core/types";
import { emailSuggestion, isEmail, normalEmail } from "@shop/customer/checkout/email";
import { Button, Input } from "@shop/ui/primitives";
import { useGuestT } from "@/i18n/guest-order";
import { useGuestContact, useLetterActions } from "../queries";

/** Where the letters of this order go and how the last one is doing; send it again, correct the address. */
export function LetterPanel({ id }: { id: string }) {
  const t = useGuestT();
  const { data: contact } = useGuestContact(id);
  const [editing, setEditing] = useState(false);
  const { again, change } = useLetterActions(id, () => setEditing(false));
  if (!contact) return null;
  const failed = contact.letterStatus === "FAILED";
  return (
    <section className={`nb mb-5 flex flex-col gap-3 p-4 ${failed ? "border-[color-mix(in_srgb,var(--warn)_45%,transparent)]" : ""}`}>
      <div className="flex items-start gap-3" aria-live="polite">
        <LetterIcon status={contact.letterStatus} />
        <div className="min-w-0">
          <p className="text-[14px] font-semibold text-[var(--ink)] [overflow-wrap:anywhere]">{letterText(contact, t)}</p>
          <p className="mt-1 text-[13px] font-medium text-[var(--muted)]">{t("guest.letter.spam")}</p>
        </div>
      </div>
      {editing ? (
        <EmailForm initial={contact.email} saving={change.isPending} onSave={change.mutate} onCancel={() => setEditing(false)} />
      ) : (
        <div className="flex flex-wrap gap-2">
          <Button type="button" size="sm" loading={again.isPending} onClick={() => again.mutate()}>
            {t("guest.letter.again")}
          </Button>
          {contact.canChangeEmail && (
            <Button type="button" size="sm" onClick={() => setEditing(true)}>
              {t("guest.letter.change")}
            </Button>
          )}
        </div>
      )}
    </section>
  );
}

function letterText({ email, letterStatus }: GuestContact, t: ReturnType<typeof useGuestT>): string {
  if (letterStatus === "FAILED") return t("guest.letter.failed", { email });
  return t(letterStatus === "SENT" ? "guest.letter.sent" : "guest.letter.pending", { email });
}

function LetterIcon({ status }: { status: GuestContact["letterStatus"] }) {
  const cls = "mt-0.5 h-5 w-5 shrink-0";
  if (status === "FAILED") return <MailWarning className={`${cls} text-[var(--warn)]`} strokeWidth={2} />;
  if (status === "SENT") return <MailCheck className={`${cls} text-[var(--ok)]`} strokeWidth={2} />;
  return <Loader2 className={`${cls} animate-spin text-[var(--accent)]`} strokeWidth={2} />;
}

function EmailForm(p: { initial: string; saving: boolean; onSave: (email: string) => void; onCancel: () => void }) {
  const t = useGuestT();
  const [email, setEmail] = useState(p.initial);
  const [touched, setTouched] = useState(false);
  const bad = touched && !isEmail(email);
  const suggestion = emailSuggestion(email);

  function submit(e: FormEvent) {
    e.preventDefault();
    setTouched(true);
    if (isEmail(email)) p.onSave(normalEmail(email));
  }

  return (
    <form noValidate onSubmit={submit} className="flex flex-col gap-2">
      <Input
        label={t("guest.email.label")}
        type="email"
        inputMode="email"
        autoComplete="email"
        autoCapitalize="none"
        spellCheck={false}
        maxLength={254}
        value={email}
        onChange={(e) => setEmail(e.target.value)}
        status={bad ? "danger" : undefined}
        hint={bad ? t("guest.email.error") : undefined}
        aria-invalid={bad}
      />
      {suggestion && (
        <button type="button" onClick={() => setEmail(suggestion)} className="min-h-11 break-all text-left text-[13px] font-semibold text-[var(--warn)] underline underline-offset-2">
          {t("guest.email.suggest", { email: suggestion })}
        </button>
      )}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="accent" size="sm" loading={p.saving}>
          {t("guest.letter.save")}
        </Button>
        <Button type="button" size="sm" disabled={p.saving} onClick={p.onCancel}>
          {t("common.cancel")}
        </Button>
      </div>
    </form>
  );
}
