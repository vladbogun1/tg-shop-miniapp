"use client";

/** Касса monobank одного ФОПа: чья, работает ли, и что с ней можно сделать. */
import { useState, type ReactNode } from "react";
import { CircleCheck, Eraser, KeyRound, ReceiptText, Wallet } from "lucide-react";
import { toast } from "@shop/ui/toast";
import { ActionMenu } from "@/components/ui/ActionMenu";
import { useCheckCashier } from "../queries";
import { cashierActions, cashierText, type CashierAction } from "../model/sellers";
import type { Cashier } from "../model/types";
import { EraseCashierModal, TaxCodesModal, TokenModal } from "./CashierModals";

const MENU: Record<CashierAction, { label: string; icon: ReactNode; danger?: boolean }> = {
  check: { label: "Проверить кассу", icon: <CircleCheck className="h-4 w-4" /> },
  token: { label: "Заменить токен", icon: <KeyRound className="h-4 w-4" /> },
  taxCodes: { label: "Коды ставок ПРРО", icon: <ReceiptText className="h-4 w-4" /> },
  erase: { label: "Стереть токен", icon: <Eraser className="h-4 w-4" />, danger: true },
};

export function CashierRow({ cashier: c, first }: { cashier: Cashier; first: Cashier | undefined }) {
  const [modal, setModal] = useState<Exclude<CashierAction, "check"> | null>(null);
  const check = useCheckCashier(c.sellerId);
  const close = () => setModal(null);
  const run = (a: CashierAction) => {
    if (a !== "check") return setModal(a);
    check.mutate(undefined, {
      onSuccess: (r) => (r.error ? toast.error(`Касса не отвечает: ${r.error}`) : toast.success(`Касса работает${r.merchantName ? `: ${r.merchantName}` : ""}`)),
    });
  };
  const items = cashierActions(c).map((a) => ({ key: a, ...MENU[a], label: a === "token" && !c.own ? "Подключить свою кассу" : MENU[a].label, onSelect: () => run(a) }));
  return (
    <div className="flex min-w-0 items-center gap-3 border-t border-[var(--line)] pt-3">
      <Wallet className="h-4 w-4 shrink-0 text-[var(--text-muted)]" />
      <p className={`min-w-0 flex-1 break-words text-[13px] leading-snug ${c.own && !c.working ? "text-[var(--danger-ink)]" : "text-[var(--text)]"}`}>{cashierText(c, first)}</p>
      {items.length > 0 && <ActionMenu title={`Касса «${c.sellerName}»`} label={`Касса: ${c.sellerName}`} items={items} busy={check.isPending} />}
      {modal === "token" && <TokenModal cashier={c} onClose={close} />}
      {modal === "taxCodes" && <TaxCodesModal cashier={c} onClose={close} />}
      {modal === "erase" && <EraseCashierModal cashier={c} onClose={close} />}
    </div>
  );
}
