/**
 * Ветка под строкой заказа: что было вместо товара, сколько штук вернули, откуда он пришёл.
 * Один уровень вложенности; рисунок общий для админки, сайта и Mini App, цвета — из токенов приложения.
 */
import type { ReactNode } from "react";
import { cn } from "../cn";

const FAINT = "text-[color:var(--text-faint,var(--faint))]";

export type BranchTone = "accent" | "warn";

export interface BranchProps {
  /** Фото прежнего товара или значок изменения. */
  picture: ReactNode;
  tag?: ReactNode;
  tone?: BranchTone;
  text?: ReactNode;
  /** Причина, кто и когда. */
  note?: ReactNode;
  /** Справа: зачёркнутая цена или сумма возврата. */
  side?: ReactNode;
}

export function BranchList({ children, flat }: { children: ReactNode; flat?: boolean }) {
  return (
    <ul className={cn("flex flex-col", !flat && "ml-6")} data-branches>
      {flat ? children : <Joined>{children}</Joined>}
    </ul>
  );
}

function Joined({ children }: { children: ReactNode }) {
  return (
    <li className="relative">
      <ul className="branch-joined flex flex-col">{children}</ul>
    </li>
  );
}

export function Branch({ picture, tag, tone = "accent", text, note, side }: BranchProps) {
  return (
    <li className="group/branch relative flex items-start gap-2.5 py-1.5 [.branch-joined_&]:pl-6">
      {/* Уголок от строки выше; у последней ветки вертикальная черта кончается на нём. */}
      <span
        aria-hidden
        className="absolute left-0 top-0 hidden h-[22px] w-4 rounded-bl-lg border-b border-l border-[var(--line-strong)] [.branch-joined_&]:block"
      />
      <span
        aria-hidden
        className="absolute bottom-0 left-0 top-4 hidden border-l border-[var(--line-strong)] [.branch-joined_&]:block [.branch-joined_&]:group-last/branch:hidden"
      />
      <span className="grid h-8 w-8 shrink-0 place-items-center overflow-hidden rounded-[6px] bg-[var(--surface-2)] text-[var(--warn)]">
        {picture}
      </span>
      <div className="min-w-0 flex-1">
        <p className="break-words text-[13px] leading-snug">
          {tag && (
            <span className={cn("mr-1 font-semibold", tone === "warn" ? "text-[var(--warn)]" : "text-[var(--accent-hi)]")}>{tag}</span>
          )}
          {text}
        </p>
        {note && <p className={cn("break-words text-[12px] leading-snug", FAINT)}>{note}</p>}
      </div>
      {side && <span className={cn("shrink-0 whitespace-nowrap text-right text-[13px] tabular-nums", FAINT)}>{side}</span>}
    </li>
  );
}

/** Товар или число, которых в заказе больше нет. */
export function Was({ children }: { children: ReactNode }) {
  return <del className={cn("line-through", FAINT)}>{children}</del>;
}
