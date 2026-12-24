"use client";

import { Button } from "@shop/ui/admin-button";
import { useForm } from "@shop/ui/form";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { CloudDownload } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { Input } from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";
import { CURRENCIES, EXPENSE_KINDS, type Expense } from "@/features/procurement";
import { expenseFormValues, toExpenseRequest, type ExpenseFormValues } from "../model/money-form";
import { useNbuRate, useSaveExpense } from "../queries";

/** Расход партии: вид, сумма в валюте с курсом, дата, на что отнести. Окно монтируется на каждое открытие. */
export function ExpenseModal({
  batchId,
  edit,
  lines,
  defaultCurrency,
  defaultRate,
  onClose,
}: {
  batchId: number;
  edit: Expense | null;
  lines: { itemId: number; label: string }[];
  defaultCurrency: string;
  defaultRate: string;
  onClose: () => void;
}) {
  const form = useForm<ExpenseFormValues>({
    defaultValues: expenseFormValues(edit, defaultCurrency, defaultRate),
  });
  const v = form.watch();
  const set = <K extends keyof ExpenseFormValues>(key: K, value: ExpenseFormValues[K]) => form.setValue(key, value as never, { shouldDirty: true });
  const [error, setError] = useState<string | null>(null);
  const foreign = v.currency !== "UAH";

  const save = useSaveExpense(batchId, { onSaved: onClose, onError: setError });
  // Курс НБУ подставляется сам по валюте и дате расхода (подпись «по НБУ на дату»); ручная правка снимает подпись.
  const [nbuDate, setNbuDate] = useState<string | null>(null);
  // Курс, вписанный руками, пока ответ НБУ ещё в пути, поздним ответом не затирается.
  const typedRate = useRef(false);
  const rate = useNbuRate((r) => {
    if (!typedRate.current) set("rate", r);
  }, false);
  const askedKey = useRef(edit ? `${v.currency}|${v.spentOn}` : "");
  const fetchRate = (currency: string, date: string) => {
    typedRate.current = false;
    setNbuDate(date || "сегодня");
    rate.mutate({ currency, date: date || undefined });
  };
  const mutateRate = rate.mutate;
  useEffect(() => {
    const key = `${v.currency}|${v.spentOn}`;
    if (!foreign || askedKey.current === key) return;
    askedKey.current = key;
    typedRate.current = false;
    setNbuDate(v.spentOn || "сегодня");
    mutateRate({ currency: v.currency, date: v.spentOn || undefined });
  }, [v.currency, v.spentOn, foreign, mutateRate]);

  function submit() {
    const res = toExpenseRequest(v);
    if ("error" in res) return setError(res.error);
    setError(null);
    save.mutate({ edit, body: res.body });
  }

  return (
    <Modal
      dirty={form.formState.isDirty}
      open
      onClose={onClose}
      size="md"
      title={edit ? "Изменить расход" : "Добавить расход"}
      closeOnBackdrop={false}
      footer={
        <>
          <ModalCancel disabled={save.isPending} />
          <Button variant="accent" loading={save.isPending} onClick={submit}>
            Сохранить
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-4">
        <Select label="Вид" value={v.kind} options={EXPENSE_KINDS} onChange={(k) => set("kind", k)} />
        <div className="grid grid-cols-[1fr_7rem] gap-3">
          <Input
            label="Сумма"
            inputMode="decimal"
            value={v.amount}
            onChange={(e) => set("amount", e.target.value)}
            placeholder="напр. 120.00"
            hint="Минус — компенсация (вернули часть денег)."
          />
          <Select label="Валюта" value={v.currency} options={CURRENCIES.map((c) => ({ value: c, label: c }))} onChange={(c) => set("currency", c)} />
        </div>
        {foreign && (
          <div className="grid items-end gap-3 sm:grid-cols-[1fr_auto]">
            <Input
              label="Курс к гривне"
              inputMode="decimal"
              value={v.rate}
              onChange={(e) => {
                typedRate.current = true;
                setNbuDate(null);
                set("rate", e.target.value);
              }}
              placeholder="напр. 41.5"
              hint={nbuDate ? `по НБУ на ${nbuDate}` : undefined}
            />
            <Button
              variant="outline"
              icon={<CloudDownload className="h-4 w-4" />}
              loading={rate.isPending}
              onClick={() => fetchRate(v.currency, v.spentOn)}
              className="sm:mb-[2px]"
            >
              Курс НБУ
            </Button>
          </div>
        )}
        <div className="grid gap-3 sm:grid-cols-2">
          <Input label="Дата расхода" type="date" value={v.spentOn} onChange={(e) => set("spentOn", e.target.value)} />
          <Select
            label="На что"
            value={v.scope}
            options={[
              { value: "ALL", label: "На всю поставку" },
              ...lines.map((l) => ({
                value: String(l.itemId),
                label: l.label,
              })),
            ]}
            onChange={(s) => set("scope", s)}
          />
        </div>
        <Input
          label="Примечание"
          value={v.note}
          onChange={(e) => set("note", e.target.value)}
          maxLength={255}
          placeholder="напр. DHL, накладная 123"
        />
        {error && (
          <p role="alert" className="text-[13px] text-[var(--danger-ink)]">
            {error}
          </p>
        )}
      </div>
    </Modal>
  );
}
