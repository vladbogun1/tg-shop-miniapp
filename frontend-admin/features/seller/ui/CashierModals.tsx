"use client";

/** Окна кассы. Токен живёт только в поле окна; менять и стирать его можно с кодом из приложения (2FA). */
import { useState, type FormEvent, type ReactNode } from "react";
import { errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { Input } from "@/components/ui/Input";
import { CODE_LENGTH, CodeInput } from "@/features/staff";
import { useEraseCashier, useSetCashierToken, useSetTaxCodes } from "../queries";
import type { Cashier } from "../model/types";

const FORM = "cashier-form";

interface FrameProps {
  title: string;
  submit: string;
  busy: boolean;
  ready: boolean;
  dirty: boolean;
  danger?: boolean;
  onSubmit: () => void;
  onClose: () => void;
  children: ReactNode;
}

function FormModal({ title, submit, busy, ready, dirty, danger, onSubmit, onClose, children }: FrameProps) {
  const send = (e: FormEvent) => {
    e.preventDefault();
    if (ready && !busy) onSubmit();
  };
  return (
    <Modal
      open
      onClose={onClose}
      title={title}
      size="sm"
      closeOnBackdrop={false}
      dirty={dirty && !busy}
      footer={
        <>
          <ModalCancel disabled={busy} />
          <Button variant={danger ? "danger" : "accent"} type="submit" form={FORM} loading={busy} disabled={!ready}>
            {submit}
          </Button>
        </>
      }
    >
      <form id={FORM} onSubmit={send} className="flex min-w-0 flex-col gap-4">
        {children}
      </form>
    </Modal>
  );
}

/** Код и ошибка сервера: после отказа код вводится заново (он одноразовый). */
function useStepUp() {
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const field = (
    <>
      <CodeInput
        id="cashier-code"
        label="Ваш код из приложения"
        value={code}
        onChange={(v) => {
          setCode(v);
          if (v) setError(null);
        }}
        error={!!error}
      />
      {error && (
        <p role="alert" className="text-[13px] text-[var(--danger-ink)]">
          {error}
        </p>
      )}
    </>
  );
  const onFail = (e: unknown) => {
    setError(errorMessage(e, undefined, "Не получилось"));
    setCode("");
  };
  return { code, complete: code.length === CODE_LENGTH, field, onFail };
}

export function TokenModal({ cashier, onClose }: { cashier: Cashier; onClose: () => void }) {
  const [token, setToken] = useState("");
  const step = useStepUp();
  const save = useSetCashierToken(cashier.sellerId, { onDone: onClose, onFail: step.onFail });
  return (
    <FormModal
      title={cashier.own ? `Новый токен кассы «${cashier.sellerName}»` : `Касса «${cashier.sellerName}»`}
      submit={cashier.own ? "Заменить токен" : "Подключить кассу"}
      busy={save.isPending}
      ready={token.trim() !== "" && step.complete}
      dirty={token !== ""}
      onSubmit={() => save.mutate({ token: token.trim(), code: step.code })}
      onClose={onClose}
    >
      <Input
        id="cashier-token"
        label="Токен эквайринга monobank"
        type="password"
        autoComplete="new-password"
        autoCapitalize="off"
        spellCheck={false}
        value={token}
        onChange={(e) => setToken(e.target.value)}
        hint="web.monobank.ua → «Інтернет-еквайринг». Проверим его в банке; потом будут видны только последние 4 символа"
      />
      <p className="text-[13px] leading-snug text-[var(--text-muted)]">
        {cashier.own ? "Подойдёт только токен того же мерчанта: через него возвращаются деньги по старым счетам." : "После подключения счета и чеки новых заказов этого ФОПа пойдут через его кассу, а деньги придут на его счёт."}
      </p>
      {step.field}
    </FormModal>
  );
}

export function EraseCashierModal({ cashier, onClose }: { cashier: Cashier; onClose: () => void }) {
  const step = useStepUp();
  const erase = useEraseCashier(cashier.sellerId, { onDone: onClose, onFail: step.onFail });
  return (
    <FormModal title={`Стереть токен кассы «${cashier.sellerName}»?`} submit="Стереть токен" danger busy={erase.isPending} ready={step.complete} dirty={false} onSubmit={() => erase.mutate(step.code)} onClose={onClose}>
      <p className="text-[14px] leading-relaxed text-[var(--text-muted)]">Если через кассу уже выставляли счета, заказы этого ФОПа нельзя будет оплатить онлайн, а деньги вернуть, пока вы не введёте токен снова. Если счетов не было, его заказы опять пойдут через основную кассу.</p>
      {step.field}
    </FormModal>
  );
}

export function TaxCodesModal({ cashier, onClose }: { cashier: Cashier; onClose: () => void }) {
  const [codes, setCodes] = useState(cashier.taxCodes);
  const save = useSetTaxCodes(cashier.sellerId, onClose);
  const changed = codes.trim() !== cashier.taxCodes;
  return (
    <FormModal title={`Коды ставок «${cashier.sellerName}»`} submit="Сохранить" busy={save.isPending} ready={changed} dirty={changed} onSubmit={() => save.mutate(codes.trim())} onClose={onClose}>
      <Input id="cashier-tax" label="Коды налоговых ставок" value={codes} autoComplete="off" onChange={(e) => setCodes(e.target.value)} hint="Как в кабинете ПРРО этого ФОПа, через запятую. Пусто: ставка кассы по умолчанию" />
    </FormModal>
  );
}
