"use client";

/**
 * «Замовляли без входу? Додати замовлення»: почта из заказа → код из письма → выбрать заказы → добавить в аккаунт.
 * Одна форма для сайта и Mini App; открывается по кнопке, грузится отдельным чанком (dynamic) вместе с текстами.
 */
import { skipToken, useQuery, useQueryClient } from "@tanstack/react-query";
import { useMemo, useState, type FormEvent } from "react";
import { shortOrderId } from "@shop/core/format";
import { ApiError } from "@shop/core/errors";
import type { Locale, LooseT } from "@shop/core/i18n";
import type { GuestOrderToAdd, OrderSummary } from "@shop/core/types";
import { useApiMutation } from "@shop/ui/mutation";
import { Button, Input } from "@shop/ui/primitives";
import { toast } from "@shop/ui/toast";
import { emailSuggestion, isEmail, normalEmail } from "../../checkout/email";
import { GUEST_CLAIM_TEXTS } from "../../i18n/guest-claim";
import { withScopedTexts } from "../../i18n/scoped-texts";
import { meKeys } from "../../account/keys";
import type { GuestClaimApi } from "../claim-api";
import { orderKeys } from "../keys";
import { forgetCode, pendingCodeEmail, rememberCodeSent } from "./pending-code";

const DIGITS = 6;

/** Столько же сервер помнит введённый код. */
const FOUND_MS = 30 * 60_000;

/** Найденные заказы живут в кэше: случайно закрытая форма не требует нового кода; выход из аккаунта их стирает. */
function useFound() {
  const qc = useQueryClient();
  const { data } = useQuery<GuestOrderToAdd[] | null>({ queryKey: meKeys.guestClaim, queryFn: skipToken, gcTime: FOUND_MS });
  const setFound = (orders: GuestOrderToAdd[] | null) => void qc.setQueryData(meKeys.guestClaim, orders);
  return [data ?? null, setFound] as const;
}

interface Props {
  api: GuestClaimApi;
  t: LooseT;
  locale: Locale;
  /** Имя аккаунта, в который добавляем; null — не знаем. */
  account: string | null;
  /** Дата и сумма заказа словами приложения. */
  describe: (order: OrderSummary) => string;
  onClose?: () => void;
}

function useClaimT(t: LooseT, locale: Locale) {
  return useMemo(() => withScopedTexts<string, keyof (typeof GUEST_CLAIM_TEXTS)["ru"]>(t, locale, GUEST_CLAIM_TEXTS), [t, locale]);
}
type ClaimT = ReturnType<typeof useClaimT>;

const textOf = (e: unknown, t: ClaimT) => (e instanceof ApiError && e.message ? e.message : t("claim.failed"));

export function GuestOrderClaim({ api, t: appT, locale, account, describe, onClose }: Props) {
  const t = useClaimT(appT, locale);
  // На сервере не рендерится (открывают кнопкой или внутри кабинета, который ждёт входа): хранилище можно читать сразу.
  const [email, setEmail] = useState(pendingCodeEmail);
  const [found, setFound] = useFound();

  function restart() {
    forgetCode();
    setFound(null);
    setEmail(null);
  }

  return (
    <section className="nb flex flex-col gap-4 p-5 text-left" aria-label={t("claim.title")}>
      <h2 className="font-display text-[17px] font-extrabold uppercase leading-tight tracking-[.02em] text-[var(--ink)]">{t("claim.title")}</h2>
      {found ? (
        <ChooseStep api={api} t={t} account={account} describe={describe} found={found} onLeft={setFound} onRestart={restart} />
      ) : email ? (
        <CodeStep api={api} t={t} email={email} onFound={setFound} onRestart={restart} />
      ) : (
        <EmailStep api={api} t={t} onSent={setEmail} />
      )}
      {onClose && (
        <Button type="button" variant="ghost" size="sm" onClick={onClose}>
          {t("common.close")}
        </Button>
      )}
    </section>
  );
}

function EmailStep({ api, t, onSent }: { api: GuestClaimApi; t: ClaimT; onSent: (email: string) => void }) {
  const [email, setEmail] = useState("");
  const [touched, setTouched] = useState(false);
  const { mutate, isPending, error, reset } = useApiMutation<void, string>({
    mutationFn: api.sendCode,
    toastOnError: false,
    onSuccess: (_, sentTo) => {
      rememberCodeSent(sentTo);
      onSent(sentTo);
    },
  });
  const bad = touched && !isEmail(email);
  const suggestion = emailSuggestion(email);
  const hint = bad ? t("claim.emailError") : error ? textOf(error, t) : undefined;

  function submit(e: FormEvent) {
    e.preventDefault();
    setTouched(true);
    if (isEmail(email)) mutate(normalEmail(email));
  }

  return (
    <form noValidate onSubmit={submit} className="flex flex-col gap-3">
      <p className="text-[14px] font-medium text-[var(--muted)]">{t("claim.text")}</p>
      <Input
        label={t("claim.email")}
        type="email"
        inputMode="email"
        autoComplete="email"
        autoCapitalize="none"
        spellCheck={false}
        maxLength={254}
        value={email}
        onChange={(e) => {
          if (error) reset();
          setEmail(e.target.value);
        }}
        status={hint ? "danger" : undefined}
        hint={hint}
        aria-invalid={!!hint}
      />
      {suggestion && (
        <button
          type="button"
          onClick={() => setEmail(suggestion)}
          className="min-h-11 break-all text-left text-[13px] font-semibold text-[var(--warn)] underline underline-offset-2"
        >
          {t("claim.suggest", { email: suggestion })}
        </button>
      )}
      <Button type="submit" variant="accent" fullWidth wrap loading={isPending}>
        {t("claim.send")}
      </Button>
    </form>
  );
}

interface CodeProps {
  api: GuestClaimApi;
  t: ClaimT;
  email: string;
  onFound: (orders: GuestOrderToAdd[]) => void;
  onRestart: () => void;
}

function CodeStep({ api, t, email, onFound, onRestart }: CodeProps) {
  const [code, setCode] = useState("");
  const open = useApiMutation<GuestOrderToAdd[], string>({ mutationFn: api.open, toastOnError: false, onSuccess: onFound });
  const again = useApiMutation<void>({
    mutationFn: () => api.sendCode(email),
    success: t("claim.resent"),
    errorFallback: t("claim.failed"),
    onSuccess: () => {
      rememberCodeSent(email);
      setCode("");
      open.reset();
    },
  });

  function submit(e: FormEvent) {
    e.preventDefault();
    if (code.length === DIGITS) open.mutate(code);
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-3">
      <p className="text-[14px] font-medium text-[var(--muted)] [overflow-wrap:anywhere]">{t("claim.codeText", { email })}</p>
      <Input
        label={t("claim.code")}
        inputMode="numeric"
        autoFocus
        autoComplete="one-time-code"
        value={code}
        onChange={(e) => {
          if (open.error) open.reset();
          setCode(e.target.value.replace(/\D/g, "").slice(0, DIGITS));
        }}
        status={open.error ? "danger" : undefined}
        hint={open.error ? textOf(open.error, t) : undefined}
        aria-invalid={!!open.error}
      />
      <Button type="submit" variant="accent" fullWidth wrap loading={open.isPending} disabled={code.length !== DIGITS}>
        {t("claim.open")}
      </Button>
      <div className="flex flex-wrap gap-2">
        <Button type="button" size="sm" loading={again.isPending} onClick={() => again.mutate()}>
          {t("claim.again")}
        </Button>
        <Button type="button" size="sm" onClick={onRestart}>
          {t("claim.otherEmail")}
        </Button>
      </div>
    </form>
  );
}

interface ChooseProps {
  api: GuestClaimApi;
  t: ClaimT;
  account: string | null;
  describe: (order: OrderSummary) => string;
  found: GuestOrderToAdd[];
  /** Что осталось не добавлено. */
  onLeft: (orders: GuestOrderToAdd[]) => void;
  onRestart: () => void;
}

function ChooseStep({ api, t, account, describe, found, onLeft, onRestart }: ChooseProps) {
  const [skipped, setSkipped] = useState<string[]>([]);
  const [problems, setProblems] = useState<Record<string, string>>({});
  const chosen = found.filter((f) => f.canAdd && !skipped.includes(f.order.id)).map((f) => f.order.id);
  const add = useApiMutation({
    mutationFn: () => api.add(chosen),
    toastOnError: false,
    invalidate: [orderKeys.list()],
    onSuccess: (results) => {
      const added = results.filter((r) => r.problem === null).map((r) => r.orderId);
      setProblems(Object.fromEntries(results.flatMap((r) => (r.problem === null ? [] : [[r.orderId, r.problem]]))));
      if (added.length === 0) return;
      forgetCode();
      toast.success(t("claim.added"));
      onLeft(found.filter((f) => !added.includes(f.order.id)));
    },
  });

  // The half hour to choose may run out, or the mailbox is not the one: the form must not be a dead end.
  const otherEmail = (
    <Button type="button" size="sm" className="self-start" onClick={onRestart}>
      {t("claim.otherEmail")}
    </Button>
  );
  if (found.length === 0) {
    return (
      <>
        <p className="text-[14px] font-medium text-[var(--muted)]">{t("claim.none")}</p>
        {otherEmail}
      </>
    );
  }
  const toggle = (id: string) => setSkipped((s) => (s.includes(id) ? s.filter((x) => x !== id) : [...s, id]));

  return (
    <div className="flex flex-col gap-3">
      <p className="text-[14px] font-medium text-[var(--muted)]">{t("claim.chooseText")}</p>
      <ul className="flex flex-col gap-2">
        {found.map(({ order, canAdd }) => {
          const note = canAdd ? problems[order.id] : t("claim.unpaid");
          return (
            <li key={order.id}>
              <label className="flex min-h-11 items-center gap-3 rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] p-3">
                <input
                  type="checkbox"
                  className="h-5 w-5 shrink-0 accent-[var(--accent)]"
                  checked={chosen.includes(order.id)}
                  disabled={!canAdd || add.isPending}
                  onChange={() => toggle(order.id)}
                />
                <span className="min-w-0">
                  <span className="block font-display text-[15px] font-bold text-[var(--ink)]">{shortOrderId(order.id)}</span>
                  <span className="block text-[13px] text-[var(--muted)]">{describe(order)}</span>
                  {note && <span className="block text-[13px] font-semibold text-[var(--warn)]">{note}</span>}
                </span>
              </label>
            </li>
          );
        })}
      </ul>
      {account && <p className="text-[14px] font-semibold text-[var(--ink)] [overflow-wrap:anywhere]">{t("claim.account", { name: account })}</p>}
      {!!add.error && (
        <p role="alert" className="text-[13px] font-semibold text-[var(--danger)]">
          {textOf(add.error, t)}
        </p>
      )}
      <Button type="button" variant="accent" fullWidth wrap loading={add.isPending} disabled={chosen.length === 0} onClick={() => add.mutate()}>
        {t("claim.add")}
      </Button>
      {!!add.error && otherEmail}
    </div>
  );
}
