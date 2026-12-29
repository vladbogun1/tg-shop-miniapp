"use client";

import { useState, type FormEvent } from "react";
import { Button, Input } from "@shop/ui/primitives";
import { useGuestT } from "@/i18n/guest-order";
import { ApiError } from "@/lib/api";
import { useEnterOrder } from "../queries";
import { LinkProblem } from "./LinkProblem";
import { InAccount } from "./ToAccountPanel";

const DIGITS = 4;

/** The link was opened in another browser: a forwarded letter alone must not show the address and the phone. */
export function EnterOrder({ id, token }: { id: string; token: string }) {
  const t = useGuestT();
  const [digits, setDigits] = useState("");
  const { mutate, isPending, error, reset } = useEnterOrder(id, token);

  if (error instanceof ApiError && error.code === "GUEST_LINK_INVALID") return <LinkProblem kind="stale" />;
  if (error instanceof ApiError && error.code === "GUEST_ORDER_LINKED") return <InAccount id={id} />;

  function submit(e: FormEvent) {
    e.preventDefault();
    if (digits.length === DIGITS) mutate(digits);
  }

  return (
    <form onSubmit={submit} className="nb hud-frame mx-auto flex max-w-[460px] flex-col gap-4 p-6">
      <h1 className="font-display text-[22px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)]">{t("guest.enter.title")}</h1>
      <p className="text-[14px] font-medium text-[var(--muted)]">{t("guest.enter.text")}</p>
      <Input
        label={t("guest.enter.label")}
        inputMode="numeric"
        autoComplete="off"
        maxLength={DIGITS}
        value={digits}
        onChange={(e) => {
          if (error) reset();
          setDigits(e.target.value.replace(/\D/g, "").slice(0, DIGITS));
        }}
        status={error ? "danger" : undefined}
        hint={error ? (error instanceof ApiError ? error.message : t("guest.enter.failed")) : undefined}
        aria-invalid={!!error}
      />
      <Button type="submit" variant="accent" size="lg" fullWidth wrap loading={isPending} disabled={digits.length !== DIGITS}>
        {t("guest.enter.submit")}
      </Button>
    </form>
  );
}
