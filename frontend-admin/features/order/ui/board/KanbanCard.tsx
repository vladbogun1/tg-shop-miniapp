"use client";

/**
 * KanbanCard — the dense card of the desktop board: three lines, so six columns fit a laptop screen.
 * Line 1: customer · time · optional action. Line 2: total · photos · unread and marks (site or guest, ad,
 * exchange, delivery) as icons. Line 3: payment, return and parcel chips in short words + the order id.
 * A guest's card (placed without signing in) is tinted whole, a postponed one is blue (card-tint.ts). What is shortened is in the tooltips. The column is a CSS container: under 245px the id and the word
 * «Аванс» go. The phone and the table keep the roomier OrderCard.
 */
import type { CSSProperties, ReactNode } from "react";
import { Ban, Check, Clock, Globe, Mail, Megaphone, MessageCircle, Repeat, Store, Truck, Undo2, Wallet } from "lucide-react";
import { formatShortDateTime, timeAgo } from "@shop/core/time";
import { stageTone } from "@/features/delivery";
import { isOverdue, timeLeft } from "@/features/payment";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { money } from "@/lib/money";
import type { AdminOrderCard } from "../../api";
import { backHint, cardView, paymentHint, stageHint, type CardView } from "../../model/card-view";
import { DELIVERY_LABEL, shortId } from "../../model/status";
import { useAdMark } from "../../queries/ad-mark";
import { GUEST_TINT, POSTPONED_TINT } from "./card-tint";

interface Props {
  order: AdminOrderCard;
  onClick?: () => void;
  /** dnd-kit dragging visual */
  dragging?: boolean;
  /** Touch screens: a small button in the first line. */
  headerAction?: ReactNode;
  /** Shown in «Едет назад»: only the units on their way back. */
  returning?: boolean;
}

const HUE = {
  ok: "var(--ok)",
  warn: "var(--warn)",
  danger: "#F87171",
  info: "var(--info)",
  accent: "var(--accent-hi)",
  neutral: "var(--text-muted)",
  back: "var(--st-returning)",
};
const ICON = "h-3 w-3 shrink-0";
const MARK = "h-3.5 w-3.5";

function Chip({ hue, title, children }: { hue: keyof typeof HUE; title: string; children: ReactNode }) {
  return (
    <span title={title} className="chip-tint shrink-0 !gap-1 !px-1.5 !py-px !text-[10.5px] !tracking-[.03em]" style={{ "--chip": HUE[hue] } as CSSProperties}>
      {children}
    </span>
  );
}

function PayChip({ order }: { order: AdminOrderCard }) {
  const { state, title } = paymentHint(order);
  if (state === "PAID") {
    return (
      <Chip hue="ok" title={title}>
        <Check className={ICON} strokeWidth={3} />
        Оплачен
      </Chip>
    );
  }
  if (state === "PARTIAL") {
    return (
      <Chip hue="warn" title={title}>
        <Wallet className={ICON} />
        <span className="@max-[245px]:hidden">Аванс</span>
        {money(order.receivedMinor, order.currency)}
      </Chip>
    );
  }
  if (state === "AWAITING") {
    const due = order.paymentDueAt as string;
    const late = isOverdue(due);
    return (
      <Chip hue={late ? "danger" : order.paymentPostponed ? "info" : "warn"} title={title}>
        <Clock className={ICON} strokeWidth={3} />
        {late ? "Просрочен" : `${order.paymentPostponed ? "Отложен" : "Ждёт"} ${timeLeft(due) || "оплаты"}`}
      </Chip>
    );
  }
  return (
    <Chip hue="neutral" title={title}>
      <Wallet className={ICON} />
      Не оплачен
    </Chip>
  );
}

function Chips({ order, units, returning }: { order: AdminOrderCard; units: number; returning?: boolean }) {
  const back = backHint(order, units, returning);
  const stage = stageHint(order, returning);
  return (
    <span className="flex max-w-full shrink-0 flex-wrap items-center gap-1">
      <PayChip order={order} />
      {back && (
        <Chip hue="back" title={back.title}>
          <Undo2 className={ICON} />
          {back.text}
        </Chip>
      )}
      {order.cancelRequestStatus === "PENDING" && (
        <Chip hue="warn" title="Покупатель просит отменить оплаченный заказ">
          <Ban className={ICON} />
          Отмена?
        </Chip>
      )}
      {stage && (
        <Chip hue={stageTone(stage.stage)} title={stage.title}>
          {stage.text}
        </Chip>
      )}
    </span>
  );
}

function Mark({ label, className, children }: { label: string; className: string; children: ReactNode }) {
  return (
    <span role="img" aria-label={label} title={label} className={className}>
      {children}
    </span>
  );
}

function exchangeLabel(order: AdminOrderCard): string | null {
  if (order.exchangeOfId) return `Замена по обмену из заказа ${shortId(order.exchangeOfId)}`;
  const next = order.exchangeOrderIds ?? [];
  return next.length > 0 ? `Обмен: новый заказ ${next.map(shortId).join(", ")}` : null;
}

function Marks({ order }: { order: AdminOrderCard }) {
  const ad = useAdMark(order.id);
  const exchange = exchangeLabel(order);
  const delivery = order.deliveryMethod ? DELIVERY_LABEL[order.deliveryMethod] : "Доставка не выбрана";
  return (
    <span className="ml-auto flex shrink-0 items-center gap-1.5 @max-[245px]:gap-1">
      {order.unreadCount > 0 && (
        <Chip hue="danger" title="Непрочитанные сообщения">
          <MessageCircle className={ICON} />
          {order.unreadCount}
        </Chip>
      )}
      {order.source === "WEB" && (
        <Mark label={order.guest ? "Гость: заказ с сайта без входа" : "Заказ с сайта"} className={order.guest ? "text-[var(--warn)]" : "text-[var(--info)]"}>
          {order.guest ? <Mail className={MARK} /> : <Globe className={MARK} />}
        </Mark>
      )}
      {ad && (
        <Mark label={`Реклама: ${ad.name}. Перешёл ${formatShortDateTime(ad.clickedAt)}`} className="text-[var(--accent-hi)]">
          <Megaphone className={MARK} />
        </Mark>
      )}
      {exchange && (
        <Mark label={exchange} className="text-[var(--accent-hi)]">
          <Repeat className={MARK} />
        </Mark>
      )}
      <Mark label={delivery} className="text-[var(--text-muted)]">
        {order.deliveryMethod === "NOVA_POSHTA" ? <Truck className={MARK} /> : <Store className={MARK} />}
      </Mark>
    </span>
  );
}

/** Tiny overlapping photos; «×N» when there is more than one unit. */
function Photos({ view, returning, max }: { view: CardView; returning?: boolean; max: number }) {
  return (
    // Nothing in this line shrinks: in a narrow column the marks go to the next line instead of being cut.
    <span className="flex shrink-0 items-center gap-1" title={view.linesTitle}>
      {view.lines.slice(0, max).map((l, i) => (
        <Image
          key={i}
          src={l.imageUrl ?? undefined}
          alt={l.title}
          size={48}
          className={cn(
            "h-[22px] w-[22px] shrink-0 rounded-[5px] border border-[var(--line)] bg-[var(--surface-2)]",
            i > 0 && "-ml-2.5",
            // A line given back in full is greyed out: it is no longer with the customer.
            !returning && (l.returned ?? 0) >= l.quantity && "opacity-35 grayscale"
          )}
        />
      ))}
      {(view.units > 1 || view.lines.length === 0) && <span className="tabular text-[11.5px] font-semibold text-[var(--text-muted)]">×{view.units}</span>}
    </span>
  );
}

export function KanbanCard({ order, onClick, dragging, headerAction, returning }: Props) {
  const view = cardView(order, returning);
  const id = shortId(order.id);
  return (
    <div
      onClick={onClick}
      className={cn(
        "card card-hover nb-press cursor-pointer px-2.5 py-2",
        // Placed without signing in: no Telegram, reached by e-mail and phone — seen from afar.
        // Postponed goes first: the mail icon still marks a guest.
        order.paymentPostponed ? POSTPONED_TINT : order.guest && GUEST_TINT,
        dragging && "rotate-[1.5deg] border-[var(--line-strong)] opacity-95 shadow-[var(--shadow-3)]"
      )}
    >
      <div className="flex items-center gap-2">
        <span className="min-w-0 flex-1 truncate text-[13.5px] font-semibold text-[var(--text)]" title={`${order.customerName || "Без имени"} · ${id}`}>
          {order.customerName || "Без имени"}
        </span>
        <span className="tabular shrink-0 whitespace-nowrap text-[11px] text-[var(--text-faint)]" title={formatShortDateTime(order.createdAt)}>
          {timeAgo(order.createdAt)}
        </span>
        {headerAction}
      </div>

      <div className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 @max-[245px]:gap-x-1.5">
        <span className="font-display tabular shrink-0 whitespace-nowrap text-[15px] font-bold text-[var(--ink)]" title={view.amountTitle}>
          {money(view.amountMinor, order.currency)}
        </span>
        <Photos view={view} returning={returning} max={order.unreadCount > 0 ? 1 : 3} />
        <Marks order={order} />
      </div>

      <div className="mt-1.5 flex items-center gap-1.5">
        <Chips order={order} units={view.units} returning={returning} />
        {/* The id takes what is left of the line and gives way first. */}
        <span className="font-display tabular ml-auto min-w-0 truncate text-[11px] font-semibold text-[var(--text-faint)] @max-[245px]:hidden" title={id}>
          {id}
        </span>
      </div>
    </div>
  );
}
