"use client";

/** Один кабинет НП: чем занят, ключ (хвостом), отправитель и меню «⋯». Отправитель раскрывается по нажатию. */
import { useState, type ReactNode } from "react";
import { ChevronDown, CircleCheck, CircleX, DoorClosed, DoorOpen, Download, Eraser, KeyRound, Pencil, Trash2 } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { Badge } from "@/components/ui/Badge";
import { cn } from "@/lib/cn";
import { useAccountStep, useCheckKey } from "../../account-queries";
import { accountActions, accountJob, keyNeededText, keyText, selectQuestion, stepQuestion, type AccountAction, type Question } from "../../model/accounts";
import type { KeyCheck, NpAccount } from "../../model/types";
import { ChangeKeyModal, RenameModal } from "./AccountModals";
import { SenderForm } from "./SenderForm";

const MENU: Record<AccountAction, { label: string; icon: ReactNode; danger?: boolean }> = {
  check: { label: "Проверить ключ", icon: <CircleCheck className="h-4 w-4" /> },
  load: { label: "Обновить данные из НП", icon: <Download className="h-4 w-4" /> },
  rename: { label: "Переименовать", icon: <Pencil className="h-4 w-4" /> },
  key: { label: "Заменить ключ", icon: <KeyRound className="h-4 w-4" /> },
  close: { label: "Закрыть кабинет", icon: <DoorClosed className="h-4 w-4" /> },
  reopen: { label: "Открыть снова", icon: <DoorOpen className="h-4 w-4" /> },
  eraseKey: { label: "Стереть ключ", icon: <Eraser className="h-4 w-4" />, danger: true },
  remove: { label: "Удалить кабинет", icon: <Trash2 className="h-4 w-4" />, danger: true },
};

/** Действия карточки: вопрос перед важным, окно для полей. */
function useCardActions(a: NpAccount, creating: NpAccount | undefined) {
  const ask = useConfirm();
  const step = useAccountStep(a.id);
  const check = useCheckKey(a.id);
  const [modal, setModal] = useState<"rename" | "key" | null>(null);
  const confirmed = (q: Question) =>
    ask({
      title: q.title,
      message: (
        <div className="flex flex-col gap-2">
          {q.lines.map((t) => (
            <p key={t}>{t}</p>
          ))}
        </div>
      ),
      confirmLabel: q.confirmLabel,
      danger: q.danger,
    });
  const select = async () => {
    if (await confirmed(selectQuestion(a, creating))) step.mutate("select");
  };
  const run = async (action: AccountAction) => {
    if (action === "check") return check.mutate();
    if (action === "load") return step.mutate("loadSender");
    if (action === "rename" || action === "key") return setModal(action);
    if (action === "reopen" || (await confirmed(stepQuestion(a, action)))) step.mutate(action);
  };
  return { modal, closeModal: () => setModal(null), select, run, check, busy: step.isPending || check.isPending, selecting: step.isPending && step.variables === "select" };
}

function AccountTitle({ a }: { a: NpAccount }) {
  return (
    <div className="min-w-0 flex-1">
      <div className="flex min-w-0 flex-wrap items-center gap-2">
        <h3 className="min-w-0 break-words text-[15px] font-semibold text-[var(--ink)]">{a.name}</h3>
        {a.creating && <Badge tone="accent">создаёт новые ТТН</Badge>}
        {a.closed && <Badge>закрыт</Badge>}
      </div>
      <p className="mt-1 text-[13px] leading-snug text-[var(--text-muted)]">{accountJob(a)}</p>
      <p className={cn("tabular mt-0.5 text-[12.5px]", a.keyState === "SET" ? "text-[var(--text-faint)]" : "text-[var(--danger-ink)]")}>{keyText(a)}</p>
      {a.closed && keyNeededText(a) && <p className="mt-0.5 text-[12.5px] leading-snug text-[var(--text-faint)]">{keyNeededText(a)}</p>}
    </div>
  );
}

function SelectButton({ a, loading, onClick }: { a: NpAccount; loading: boolean; onClick: () => void }) {
  return (
    <Button size="sm" variant="accent" className="max-sm:w-full" loading={loading} disabled={!!a.notReady} title={a.notReady ?? undefined} onClick={onClick}>
      Создавать ТТН здесь
    </Button>
  );
}

/** Отправитель раскрывается по нажатию; скрытая форма остаётся на месте, и правки в ней не теряются. */
function SenderSection({ a, initiallyOpen, select }: { a: NpAccount; initiallyOpen: boolean; select: ReactNode }) {
  const [open, setOpen] = useState(initiallyOpen);
  if (!a.sender) {
    return a.keyState === "SET" ? (
      <p className="text-[13px] text-[var(--text-muted)]">Отправитель ещё не загружен: откройте меню «⋯» и нажмите «{MENU.load.label}».</p>
    ) : null;
  }
  return (
    <>
      <div className="flex flex-wrap items-center gap-2">
        {select}
        <Button
          size="sm"
          variant="ghost"
          className="max-sm:w-full"
          aria-expanded={open}
          icon={<ChevronDown className={cn("h-4 w-4 transition-transform", open && "rotate-180")} />}
          onClick={() => setOpen((v) => !v)}
        >
          Отправитель и отделения
        </Button>
      </div>
      <div hidden={!open} className="min-w-0">
        <div className="flex min-w-0 flex-col gap-4 border-t border-[var(--line)] pt-3.5">
          {/* key: свежая копия с сервера (загрузка из кабинета, сохранение) заново заполняет форму. */}
          <SenderForm key={JSON.stringify(a.sender)} accountId={a.id} saved={a.sender} />
        </div>
      </div>
    </>
  );
}

export function AccountCard({ account: a, creating, only, superAdmin }: { account: NpAccount; creating: NpAccount | undefined; only: boolean; superAdmin: boolean }) {
  const act = useCardActions(a, creating);
  const items: MenuItem[] = accountActions(a, superAdmin).map((x) => ({ key: x, ...MENU[x], onSelect: () => void act.run(x) }));
  const selectable = superAdmin && !a.creating && !a.closed;
  return (
    <li className={cn("card-2 flex min-w-0 flex-col gap-3 rounded-[var(--r-md)] p-3.5", a.creating && "!border-[var(--accent)]", a.closed && "opacity-80")}>
      <div className="flex min-w-0 items-start gap-3">
        <AccountTitle a={a} />
        {items.length > 0 && <ActionMenu title={a.name} label={`Действия: ${a.name}`} items={items} busy={act.busy} />}
      </div>
      {act.check.data && <KeyResult check={act.check.data} />}
      {/* Единственный кабинет и тот, у которого ещё нет отделений, раскрыты сразу: там и надо работать. */}
      <SenderSection
        a={a}
        initiallyOpen={only || (!a.closed && !!a.notReady)}
        select={selectable && <SelectButton a={a} loading={act.selecting} onClick={() => void act.select()} />}
      />
      {act.modal === "key" && <ChangeKeyModal account={a} onClose={act.closeModal} />}
      {act.modal === "rename" && <RenameModal account={a} onClose={act.closeModal} />}
    </li>
  );
}

function KeyResult({ check }: { check: KeyCheck }) {
  return (
    <p
      className={cn(
        "flex items-start gap-2 break-words rounded-[var(--r-md)] border px-3 py-2.5 text-[13px]",
        check.ok
          ? "border-[color-mix(in_srgb,var(--ok)_40%,transparent)] bg-[color-mix(in_srgb,var(--ok)_10%,transparent)]"
          : "border-[color-mix(in_srgb,var(--danger)_40%,transparent)] bg-[color-mix(in_srgb,var(--danger)_10%,transparent)]",
      )}
    >
      {check.ok ? <CircleCheck className="mt-0.5 h-4 w-4 shrink-0 text-[var(--ok)]" /> : <CircleX className="mt-0.5 h-4 w-4 shrink-0 text-[var(--danger)]" />}
      <span className="min-w-0">
        {check.ok ? "Ключ принят" : "Ключ не работает"}
        {check.counterpartyName ? ` · ${check.counterpartyName}` : ""}
        {check.message ? ` — ${check.message}` : ""}
      </span>
    </p>
  );
}

