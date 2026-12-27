"use client";

import { decimal2, toMajor } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { CenterSpinner } from "@/components/ui/Spinner";
import { money } from "@/lib/money";
import { dayBefore, kyivToday } from "../model/period";
import { hryvnias, toSpend, type SpendForm } from "../model/spend-form";
import type { AdCurrency, AdLink, AdSpendDay } from "../model/types";
import { useAdMoney, useSaveSpend } from "../queries";

const CURRENCIES: { value: AdCurrency; label: string }[] = [
  { value: "UAH", label: "₴ гривны" },
  { value: "USD", label: "$ доллары" },
];
const DAYS = [
  { value: "today", label: "Сегодня" },
  { value: "yesterday", label: "Вчера" },
  { value: "date", label: "Дата" },
];

function Fields({ link, date, saved, lastRate, onClose }: { link: AdLink; date: string; saved: AdSpendDay | undefined; lastRate: number | null; onClose: () => void }) {
  const [form, setForm] = useState<Omit<SpendForm, "date">>({
    currency: saved?.currency ?? "UAH",
    amount: saved ? decimal2(toMajor(saved.inputMinor)) : "",
    rate: String(saved?.fxRate ?? lastRate ?? ""),
  });
  const [problem, setProblem] = useState<string | null>(null);
  const save = useSaveSpend(link.code, onClose);
  const inHryvnias = form.currency === "USD" ? hryvnias({ ...form, date }) : null;

  function submit(f: SpendForm) {
    const r = toSpend(f, kyivToday());
    if ("problem" in r) {
      setProblem(r.problem);
      return;
    }
    setProblem(null);
    save.mutate(r.input);
  }

  return (
    <form
      className="flex min-w-0 flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        submit({ ...form, date });
      }}
    >
      {saved && <p className="text-[12.5px] text-[var(--text-muted)]">За этот день уже внесено {money(saved.amountMinor)}. Новая сумма её заменит.</p>}
      <SegmentedControl size="sm" className="self-start" options={CURRENCIES} value={form.currency} onChange={(currency) => setForm((f) => ({ ...f, currency }))} />
      <div className="grid grid-cols-2 gap-3">
        <Input
          label="Списано"
          inputMode="decimal"
          value={form.amount}
          autoFocus
          onChange={(e) => setForm((f) => ({ ...f, amount: e.target.value }))}
          hint={inHryvnias === null ? undefined : `= ${money(inHryvnias)}`}
        />
        {form.currency === "USD" && (
          <Input label="Курс, ₴ за $" inputMode="decimal" value={form.rate} onChange={(e) => setForm((f) => ({ ...f, rate: e.target.value }))} />
        )}
      </div>
      {problem && <p role="alert" className="text-[12.5px] text-[var(--danger-ink)]">{problem}</p>}
      <p className="text-[12.5px] leading-snug text-[var(--text-muted)]">
        Сколько кабинет списал на самом деле, а не бюджет. Если знаете только сумму за несколько дней, внесите её днём запуска.
      </p>
      <div className="flex flex-wrap justify-end gap-2">
        <ModalCancel />
        <Button type="button" disabled={save.isPending} onClick={() => submit({ date, currency: "UAH", amount: "0", rate: "" })}>
          Расхода не было
        </Button>
        <Button type="submit" variant="accent" loading={save.isPending}>
          Сохранить
        </Button>
      </div>
    </form>
  );
}

/** Расход ссылки за один день. Повторный ввод заменяет сумму; то, что уже внесено, видно сразу. */
export function SpendModal({ link, initialDate, onClose }: { link: AdLink; initialDate?: string; onClose: () => void }) {
  const today = kyivToday();
  const yesterday = dayBefore(today);
  const [date, setDate] = useState(initialDate ?? yesterday);
  const [byDate, setByDate] = useState(!!initialDate);
  const day = byDate ? "date" : date === today ? "today" : "yesterday";
  const q = useAdMoney({ period: "custom", from: date, to: date }, !!date);
  // Прошлый ответ (другого дня) в поля не попадает: placeholderData держит его, пока грузится новый.
  const ready = q.data && !q.isPlaceholderData;

  return (
    <Modal open onClose={onClose} title="Расход на рекламу" size="sm" closeOnBackdrop={false}>
      <div className="flex min-w-0 flex-col gap-4">
        <p className="text-[14px] font-semibold text-[var(--text)]">{link.name}</p>
        <SegmentedControl
          size="sm"
          className="self-start"
          options={DAYS}
          value={day}
          onChange={(v) => {
            setByDate(v === "date");
            if (v !== "date") setDate(v === "today" ? today : yesterday);
          }}
        />
        {byDate && <Input label="День" type="date" value={date} max={today} onChange={(e) => setDate(e.target.value)} />}
        {!date ? null : q.isError ? (
          <p className="text-[13px] text-[var(--danger-ink)]">Не удалось загрузить внесённое. Закройте окно и попробуйте ещё раз.</p>
        ) : ready ? (
          <Fields key={date} link={link} date={date} saved={q.data?.spend.find((s) => s.code === link.code && s.date === date)} lastRate={q.data?.lastRate ?? null} onClose={onClose} />
        ) : (
          <CenterSpinner />
        )}
      </div>
    </Modal>
  );
}
