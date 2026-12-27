"use client";

/** Под составом: приз кейса, который не строка заказа (промокод на скидку, замена товара кодом), и пометки подарка. */
import { CASE_TIER_METAL, caseDiscountText } from "@shop/core/giftcase";
import { formatDateTime } from "@shop/core/time";
import { money } from "@/lib/money";
import { CASE_RARITY_LABEL, CASE_TIER_LABEL } from "@/features/gift";
import type { ReactNode } from "react";
import { cn } from "@/lib/cn";
import type { AdminOrderDetail } from "../../api";
import { ROW_BTN, ROW_BTN_REMOVE } from "./row-buttons";
import type { DetailHandlers } from "./types";

type Gift = NonNullable<AdminOrderDetail["gift"]>;
type TieredGift = Gift & { tier: NonNullable<Gift["tier"]> };

function CaseRow({ gift, title, action, children }: { gift: TieredGift; title: ReactNode; action: ReactNode; children: ReactNode }) {
  return (
    <div className="flex items-start gap-3">
      <img src={`/case/${gift.tier.toLowerCase()}/case-closed-sm.webp`} alt="" className="h-12 w-12 shrink-0 object-contain" />
      <div className="min-w-0 flex-1 text-[13px] leading-snug">
        <div className="font-semibold" style={{ color: CASE_TIER_METAL[gift.tier].ga }}>
          {title}
        </div>
        <div className="text-[12px] text-[var(--text-faint)]">{children}</div>
      </div>
      {action}
    </div>
  );
}

/**
 * Приз-скидка не строка заказа, поэтому своя «Убрать». `promo.used` — это и «использован», и «выключен в промокодах»:
 * выключенный убрать можно, а использованному откажет сервер и объяснит.
 */
function RemoveCase({ order, h }: { order: AdminOrderDetail; h: DetailHandlers }) {
  const editable = order.status === "NEW" || order.status === "APPROVED";
  if (!editable || order.giftCaseStatus == null) return null;
  return (
    <button
      type="button"
      onClick={h.onRemoveCase}
      disabled={!!h.busyKey}
      aria-label="Убрать кейс"
      className={cn(ROW_BTN, ROW_BTN_REMOVE, "shrink-0")}
    >
      Убрать
    </button>
  );
}

function Hint({ children }: { children: ReactNode }) {
  return <div className="text-[12px] text-[var(--text-faint)]">{children}</div>;
}

function promoTitle(gift: TieredGift, currency: string): string {
  if (gift.swap?.swappedAt) return `приз «${gift.prize?.title ?? "товар"}» заменён`;
  const discount = `скидка ${caseDiscountText(gift.prize!, (m) => money(m, currency))}`;
  return gift.prize ? `${discount} · ${CASE_RARITY_LABEL[gift.prize.rarity]}` : discount;
}

function promoValidity(promo: NonNullable<Gift["promo"]>): string {
  if (promo.used) return " · уже не действует: использован или выключен";
  return promo.expiresAt ? ` · до ${formatDateTime(promo.expiresAt)}` : "";
}

/** Скидка выпала, а промокод ещё не выдан: что с ним будет. */
function pendingPromoText(order: AdminOrderDetail, gift: Gift): string {
  if (order.status === "REJECTED") return "заказ отклонён — промокод не будет выдан";
  if (gift.caseStatus !== "SEALED") return "промокод на следующий заказ ещё не выдан";
  return `промокод на следующий заказ выдадим, когда покупатель откроет кейс${gift.openable ? " (уже можно)" : " — после оплаты"}`;
}

type PrizeProps = { order: AdminOrderDetail; gift: TieredGift; action: ReactNode };

function PromoPrize({ order, gift, action, promo }: PrizeProps & { promo: Gift["promo"] | null }) {
  return (
    <CaseRow gift={gift} action={action} title={`${CASE_TIER_LABEL[gift.tier]} кейс · ${promoTitle(gift, order.currency)}`}>
      {promo ? (
        <>
          промокод <span className="font-mono font-semibold text-[var(--text)]">{promo.code}</span>
          {promoValidity(promo)}
        </>
      ) : (
        "промокод удалён"
      )}
    </CaseRow>
  );
}

function PendingDiscountPrize({ order, gift, action }: PrizeProps) {
  const prize = gift.prize!;
  return (
    <CaseRow
      gift={gift}
      action={action}
      title={`${CASE_TIER_LABEL[gift.tier]} кейс · выпала скидка ${caseDiscountText(prize, (m) => money(m, order.currency))} · ${CASE_RARITY_LABEL[prize.rarity]}`}
    >
      {pendingPromoText(order, gift)}
    </CaseRow>
  );
}

/** A case prize that is not an order line: a discount code, or a product prize swapped for a code. */
function prizeIsPromo(gift: Gift): boolean {
  return !!gift.swap?.swappedAt || (gift.prize?.kind === "DISCOUNT" && !!gift.promo);
}

function GiftHints({ gift, giftDiscount }: { gift: TieredGift; giftDiscount: number }) {
  return (
    <>
      {gift.caseStatus && gift.lowMargin && (
        <Hint>🎯 Кейс разыгран с упором на скидки: в заказе товар с низкой маржой («Подарок → Упор на скидки»).</Hint>
      )}
      {giftDiscount > 0 && !gift.caseStatus && (
        <Hint>
          🎁 Покупатель выбрал гарантированную скидку вместо {CASE_TIER_LABEL[gift.tier].toLowerCase().replace(/ый$/, "ого")} кейса.
        </Hint>
      )}
    </>
  );
}

export function CaseGiftNotes({ order, h }: { order: AdminOrderDetail; h: DetailHandlers }) {
  const gift = order.gift ?? null;
  if (!gift?.tier) return null;
  const tiered = gift as TieredGift;
  const isPromo = prizeIsPromo(gift);
  const action = <RemoveCase order={order} h={h} />;
  return (
    <>
      {isPromo && <PromoPrize order={order} gift={tiered} action={action} promo={gift.promo ?? null} />}
      {gift.prize?.kind === "DISCOUNT" && !isPromo && <PendingDiscountPrize order={order} gift={tiered} action={action} />}
      <GiftHints gift={tiered} giftDiscount={order.giftDiscountMinor ?? 0} />
    </>
  );
}
