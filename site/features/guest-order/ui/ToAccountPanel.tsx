"use client";

/**
 * «Add to Telegram»: the paid order of a guest goes to an account. In the browser it was placed in the sign-in is
 * enough; opened from a letter it needs a code to the e-mail (/account/orders/add). Never by itself after the
 * sign-in: the customer sees which account it is and presses the button.
 */
import { Send } from "lucide-react";
import { ButtonLink } from "@/components/ui/ButtonLink";
import { accountName, rememberedUser, useSession } from "@/features/auth";
import { useI18n } from "@/i18n/context";
import { useGuestT } from "@/i18n/guest-order";
import { ApiError } from "@/lib/api";
import { addGuestOrderPath, guestOrderPath, orderPath } from "@/lib/order-paths";
import { useClientValue } from "@shop/ui/use-client-value";
import { Button } from "@shop/ui/primitives";
import { useAddToAccount, useContactAfterPayment, useGuestContact } from "../queries";

export function ToAccountPanel({ id }: { id: string }) {
  const t = useGuestT();
  const { href } = useI18n();
  const { data: contact } = useGuestContact(id);
  const session = useSession();
  useContactAfterPayment(id);
  if (!contact?.addToAccount) return null;
  const signedIn = session.status === "authed";
  const byCode = contact.addToAccount === "CODE";
  const next = href(byCode ? addGuestOrderPath : guestOrderPath(id));
  return (
    <section className="nb mb-5 flex flex-col items-start gap-3 p-4">
      <p className="text-[14px] font-medium text-[var(--ink)]">{t("guest.toAccount.text")}</p>
      {byCode && <p className="text-[13px] font-medium text-[var(--muted)]">{t("guest.toAccount.codeText")}</p>}
      {signedIn && !byCode ? (
        <Confirm id={id} />
      ) : (
        <ButtonLink
          href={signedIn ? next : href(`/login?next=${encodeURIComponent(next)}`)}
          variant="accent"
          size="sm"
          icon={<Send className="h-4 w-4 shrink-0" strokeWidth={2.25} />}
        >
          {t("guest.toAccount.login")}
        </ButtonLink>
      )}
    </section>
  );
}

function Confirm({ id }: { id: string }) {
  const t = useGuestT();
  const name = useClientValue(() => accountName(rememberedUser()), null);
  const add = useAddToAccount(id);
  return (
    <>
      {name && <p className="text-[14px] font-semibold text-[var(--ink)] [overflow-wrap:anywhere]">{t("guest.toAccount.account", { name })}</p>}
      {!!add.error && (
        <p role="alert" className="text-[13px] font-semibold text-[var(--danger)]">
          {add.error instanceof ApiError ? add.error.message : t("guest.letter.error")}
        </p>
      )}
      <Button type="button" variant="accent" size="sm" wrap loading={add.isPending} onClick={() => add.mutate()}>
        {t("guest.toAccount.confirm")}
      </Button>
    </>
  );
}

/** The order has already moved: the old link and the page after the bank lead to the account. */
export function InAccount({ id }: { id: string }) {
  const t = useGuestT();
  const { href } = useI18n();
  return (
    <div className="nb hud-frame mx-auto flex max-w-[560px] flex-col items-start gap-3 p-6">
      <h1 className="font-display text-[22px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)]">{t("guest.toAccount.linked.title")}</h1>
      <p className="text-[14px] font-medium text-[var(--muted)]">{t("guest.toAccount.linked.text")}</p>
      <ButtonLink href={href(orderPath(id))} variant="accent">
        {t("guest.toAccount.linked.open")}
      </ButtonLink>
    </div>
  );
}
