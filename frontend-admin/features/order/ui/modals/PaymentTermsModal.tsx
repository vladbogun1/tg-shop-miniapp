"use client";

/**
 * «Изменить оплату» — как заказ доплачивается дальше: весь остаток онлайн, своя сумма онлайн или остаток наложкой.
 * Правила и итог — в model/payment-terms; здесь только форма. Отметить уже полученные деньги — «Корректировка оплаты».
 */
import { useLayoutEffect } from "react";
import { AlertTriangle } from "lucide-react";
import { money, toMinor } from "@/lib/money";
import { Input } from "@/components/ui/Input";
import { Segment } from "@/features/payment";
import { Button } from "@shop/ui/admin-button";
import { useForm } from "@shop/ui/form";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import type { AdminOrderDetail, PaymentTermsMode } from "../../api";
import { leastCustomMinor, mayBeOptional, restMinor, termsModes, termsPlan, type TermsPlan } from "../../model/payment-terms";
import { usePaymentTermsMutation } from "../../queries/details";

const MODE_LABEL: Record<PaymentTermsMode, string> = {
  FULL: "Всё онлайн",
  CUSTOM: "Своя сумма онлайн",
  REST_ON_DELIVERY: "Остаток наложкой",
};

interface Values {
  mode: PaymentTermsMode;
  custom: string;
  optional: boolean;
}

interface Props {
  open: boolean;
  order: AdminOrderDetail;
  onClose: () => void;
  onChanged: () => void;
}

export function PaymentTermsModal({ open, order, onClose, onChanged }: Props) {
  const form = useForm<Values>({ defaultValues: { mode: "FULL", custom: "", optional: true } });
  const { reset } = form;
  const { mode, custom, optional } = form.watch();
  const m = usePaymentTermsMutation(order.id, { onSaved: onClose, onDone: onChanged });
  useLayoutEffect(() => {
    if (open) reset({ mode: "FULL", custom: "", optional: true });
  }, [open, order.id, reset]);

  const amountMinor = toMinor(custom);
  const plan = termsPlan(order, { mode, amountMinor, optional });
  const fmt = (minor: number) => money(minor, order.currency);

  function save() {
    if (!plan || plan.same) return;
    m.mutate({
      mode,
      amountMinor: mode === "CUSTOM" ? amountMinor : undefined,
      optional: plan.optional,
      receivedMinor: plan.receivedMinor,
    });
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      closeOnBackdrop={false}
      dirty={custom.trim() !== ""}
      title="Изменить оплату"
      footer={
        <>
          <ModalCancel />
          <Button variant="accent" loading={m.isPending} disabled={!plan || plan.same} onClick={save}>
            {submitLabel(plan)}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-3">
        <div className="flex flex-wrap gap-2" role="group" aria-label="Как доплачивает покупатель">
          {termsModes(order).map((value) => (
            <Segment
              key={value}
              selected={mode === value}
              label={MODE_LABEL[value]}
              sub={value === "CUSTOM" ? undefined : fmt(restMinor(order))}
              onClick={() => form.setValue("mode", value)}
            />
          ))}
        </div>
        {mode === "CUSTOM" && (
          <Input
            label={`Сколько оплатить онлайн, ${order.currency}`}
            inputMode="decimal"
            autoFocus
            {...form.register("custom")}
            placeholder="0"
            hint={rangeHint(leastCustomMinor(order), restMinor(order), fmt)}
            error={custom.trim() !== "" && !plan ? `Сумма не подходит. ${rangeHint(leastCustomMinor(order), restMinor(order), fmt)}` : undefined}
          />
        )}
        {mode !== "REST_ON_DELIVERY" && mayBeOptional(order) && (
          <div className="flex flex-col gap-2">
            <div className="field-label">Если покупатель не доплатит онлайн</div>
            <div className="flex flex-wrap gap-2" role="group" aria-label="Если покупатель не доплатит онлайн">
              <Segment selected={optional} label="Отправить с наложкой" onClick={() => form.setValue("optional", true)} />
              <Segment selected={!optional} label="Не отправлять, ждать" onClick={() => form.setValue("optional", false)} />
            </div>
          </div>
        )}
        {plan && <Outcome plan={plan} fmt={fmt} />}
        {plan && order.admin?.customerProblemReason && (plan.onDeliveryMinor > 0 || plan.optional) && <ProblemWarning />}
      </div>
    </Modal>
  );
}

/** Нижняя граница видна, только когда она есть: после предоплаты можно просить любую сумму. */
function rangeHint(least: number, most: number, fmt: (minor: number) => string): string {
  return least > 1 ? `От ${fmt(least)} до ${fmt(most)}` : `До ${fmt(most)}`;
}

function submitLabel(plan: TermsPlan | null): string {
  if (!plan) return "Введите сумму";
  return plan.same ? "Сейчас так и есть" : "Сохранить и сообщить";
}

/** Итог до сохранения: три суммы и что будет с отправкой. */
function Outcome({ plan, fmt }: { plan: TermsPlan; fmt: (minor: number) => string }) {
  const bold = "tabular font-semibold text-[var(--text)]";
  return (
    <div className="rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] px-3 py-2.5 text-[13px] text-[var(--text-muted)]">
      <p>
        Получено <b className={bold}>{fmt(plan.receivedMinor)}</b> · онлайн <b className={bold}>{fmt(plan.onlineMinor)}</b> · наложка{" "}
        <b className={bold}>{fmt(plan.onDeliveryMinor)}</b>
      </p>
      <p className="mt-1 text-[12.5px]">{outcomeText(plan, fmt)}</p>
    </div>
  );
}

function outcomeText(plan: TermsPlan, fmt: (minor: number) => string): string {
  if (plan.onlineMinor === 0) return "Заказ можно отправлять: остаток возьмёт Новая почта.";
  if (plan.optional) return `Заказ можно отправлять сразу. Не доплатит до отправки — наложка ${fmt(plan.onlineMinor + plan.onDeliveryMinor)}.`;
  return "Отправить можно будет только после доплаты.";
}

function ProblemWarning() {
  return (
    <p
      role="alert"
      className="flex items-start gap-2 rounded-[var(--r-md)] border border-[color-mix(in_srgb,var(--danger)_40%,transparent)] bg-[color-mix(in_srgb,var(--danger)_10%,transparent)] px-3 py-2.5 text-[13px] text-[var(--danger-ink)]"
    >
      <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
      Покупатель помечен проблемным: такому лучше только полная оплата онлайн, без наложки.
    </p>
  );
}
