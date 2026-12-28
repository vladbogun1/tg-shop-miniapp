"use client";

import { useState, type FormEvent } from "react";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { Input } from "@/components/ui/Input";
import { useSetPlan } from "../queries";
import { amountMinor, planForm, planOf, type PlanForm } from "../model/sellers";
import type { SellerView } from "../model/types";

const BAD_AMOUNT = "Введите сумму, например 7211598";

export function PlanModal({ seller, onClose }: { seller: SellerView; onClose: () => void }) {
  const [start] = useState(() => planForm(seller));
  const [form, setForm] = useState<PlanForm>(start);
  const save = useSetPlan(seller.id, onClose);
  const plan = planOf(form);
  const dirty = JSON.stringify(form) !== JSON.stringify(start);
  const field = (key: keyof PlanForm) => ({
    value: form[key],
    onChange: (e: { target: { value: string } }) => setForm((f) => ({ ...f, [key]: e.target.value })),
  });
  const amountError = (text: string) => (amountMinor(text) === undefined ? BAD_AMOUNT : undefined);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (plan && dirty && !save.isPending) save.mutate(plan);
  };
  return (
    <Modal
      open
      onClose={onClose}
      title={`Лимит и доля «${seller.name}»`}
      size="sm"
      closeOnBackdrop={false}
      dirty={dirty && !save.isPending}
      footer={
        <>
          <ModalCancel disabled={save.isPending} />
          <Button variant="accent" type="submit" form="seller-plan" loading={save.isPending} disabled={!plan || !dirty}>
            Сохранить
          </Button>
        </>
      }
    >
      <form id="seller-plan" onSubmit={submit} className="flex min-w-0 flex-col gap-4">
        <Input label="Лимит дохода на этот год, ₴" inputMode="decimal" autoComplete="off" {...field("limit")} error={amountError(form.limit)} hint="Пусто: без лимита. Когда останется 10%, в Telegram придёт предупреждение" />
        <Input label="Доход вне магазина за этот год, ₴" inputMode="decimal" autoComplete="off" {...field("other")} error={amountError(form.other)} hint="Всё, что ФОП получил мимо сайта и бота. Магазин прибавит это к своему обороту" />
        <Input label="Доля новых заказов" inputMode="numeric" autoComplete="off" {...field("share")} error={planOf({ ...form, limit: "", other: "" }) ? undefined : "Целое число от 0 до 100"} hint="Работает при делении по обороту. 1 и 1: поровну, 2 и 1: две трети и треть, 0: новых заказов не получает" />
      </form>
    </Modal>
  );
}
