"use client";

/** Общее для окон «Заменить товар» и «Убрать позицию»: что убираем, причина, как изменится сумма, уведомление. */
import type { ReactNode } from "react";
import { Toggle } from "@/components/ui/Toggle";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { money } from "@/lib/money";
import { NOTIFY_LABEL, reachOf } from "../../model/reach";
import type { AdminOrderDetail } from "../../api";
import { CHANGE_REASONS, moneyShift, type ChangeReason, type OrderItem } from "../../model/item-history";

export interface ItemEditProps {
  order: AdminOrderDetail;
  it: OrderItem;
  onClose: () => void;
  /** Сервер изменил заказ. */
  onDone: () => void;
}

export function Chip({ active, onClick, children }: { active: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button
      type="button"
      aria-pressed={active}
      onClick={onClick}
      className={cn(
        "nb-chip nb-press min-h-9 px-3.5 text-[13px] transition-colors pointer-coarse:min-h-11",
        active ? "nb-chip-active" : "text-[var(--text-muted)] hover:border-[var(--line-strong)] hover:text-[var(--text)]",
      )}
    >
      {children}
    </button>
  );
}

export function LeavingItem({ it, currency, struck }: { it: OrderItem; currency: string; struck?: boolean }) {
  const name = it.variantName ? `${it.title} (${it.variantName})` : it.title;
  return (
    <div className="card-2 flex items-center gap-3 p-2.5">
      <Image
        src={it.imageUrl ?? undefined}
        alt=""
        size={96}
        className="h-10 w-10 shrink-0 rounded-[var(--r-sm)] border border-[var(--line)] bg-[var(--surface-3)]"
      />
      <span className={cn("min-w-0 flex-1 break-words text-[14px] leading-snug", struck && "text-[var(--text-muted)] line-through")}>
        {name}
        {it.quantity > 1 && ` × ${it.quantity}`}
      </span>
      <span className={cn("tabular shrink-0 text-[13px] font-semibold", struck && "text-[var(--text-muted)] line-through")}>
        {money(it.gift ? 0 : it.priceMinor * it.quantity, currency)}
      </span>
    </div>
  );
}

/** Причина необязательна: повторное нажатие снимает выбор. */
export function ReasonChips({ value, onChange }: { value: ChangeReason | undefined; onChange: (r: ChangeReason | undefined) => void }) {
  return (
    <div>
      <div className="field-label mb-1.5">Причина, если нужна</div>
      <div className="flex flex-wrap gap-2">
        {CHANGE_REASONS.map((r) => (
          <Chip key={r.code} active={value === r.code} onClick={() => onChange(value === r.code ? undefined : r.code)}>
            {r.label}
          </Chip>
        ))}
      </div>
    </div>
  );
}

export function TotalShift({ order, after }: { order: AdminOrderDetail; after: number }) {
  const cur = order.currency;
  const shift = moneyShift(order, after);
  return (
    <p className="tabular text-[13px] text-[var(--text-muted)]" aria-live="polite">
      {after === order.totalMinor ? (
        <>Итого не изменится: {money(after, cur)}</>
      ) : (
        <>
          Итого {money(order.totalMinor, cur)} → <b className="text-[var(--text)]">{money(after, cur)}</b>
        </>
      )}
      {shift?.kind === "cod" && `, наложка ${shift.less ? "меньше" : "больше"} на ${money(shift.minor, cur)}`}
      {shift?.kind === "topUp" && shift.minor > 0 && `, покупателю доплатить ${money(shift.minor, cur)}`}
      {shift?.kind === "overpaid" && (
        <span className="block font-semibold text-[var(--warn)]">Покупатель уже заплатил на {money(shift.minor, cur)} больше</span>
      )}
    </p>
  );
}

/** Ни Telegram, ни e-mail — писать некому: переключатель выключен и объясняет почему. */
export function NotifyToggle({ order, value, onChange }: { order: AdminOrderDetail; value: boolean; onChange: (v: boolean) => void }) {
  const reachable = canNotify(order);
  return (
    <Toggle
      checked={reachable && value}
      disabled={!reachable}
      onChange={onChange}
      label={NOTIFY_LABEL[reachOf(order)]}
    />
  );
}

export function canNotify(order: AdminOrderDetail): boolean {
  return reachOf(order) !== "none";
}
