/** «Смена статуса»: чистые правила окна — что нужно для перехода и какое тело уходит на сервер. */
import type { OrderStatus } from "@shop/core/types";
import type { StatusChangeBody } from "../api";
import { isNovaPoshtaTtn, REJECT_REASON_LABEL, type RejectReasonCode } from "./status";

/** Reasons that mean the parcel travels back to the shop. */
export const BACK_REASONS: RejectReasonCode[] = ["REFUSED_AT_POST", "RETURNED"];

/** PAYMENT_TIMEOUT is set by the server only (not paid online within 24 h) — never offered here. */
const SYSTEM_REASONS: RejectReasonCode[] = ["PAYMENT_TIMEOUT", "MERGED"];
export const REASONS = (Object.keys(REJECT_REASON_LABEL) as RejectReasonCode[]).filter((r) => !SYSTEM_REASONS.includes(r));

export function cleanTtn(raw: string): string {
  return raw.replace(/\s+/g, "");
}

/** «Отправлен» требует ТТН у посылки Новой почты; самовывоз выдают в магазине — номера нет. */
export function ttnNeeded(target: OrderStatus, deliveryMethod: string | null | undefined): boolean {
  return target === "SHIPPED" && deliveryMethod !== "PICKUP";
}

export function ttnLooksWrong(needsTtn: boolean, ttnClean: string): boolean {
  return needsTtn && ttnClean.length > 0 && !isNovaPoshtaTtn(ttnClean);
}

export interface StatusFormState {
  hasOrder: boolean;
  needsTtn: boolean;
  ttnClean: string;
  needsReason: boolean;
  code: RejectReasonCode | null;
  reason: string;
}

/** The confirm button stays disabled until the transition has what it needs. */
export function isStatusInvalid(s: StatusFormState): boolean {
  const reasonMissing = s.needsReason && (!s.code || (s.code === "OTHER" && !s.reason.trim()));
  return !s.hasOrder || (s.needsTtn && !s.ttnClean) || reasonMissing;
}

export function buildStatusPayload(a: {
  target: OrderStatus;
  ttnClean: string;
  code: RejectReasonCode | null;
  reason: string;
  restock: boolean;
  inTransit: boolean;
  shippedReject: boolean;
}): StatusChangeBody {
  const needsReason = a.target === "REJECTED";
  return {
    status: a.target,
    trackingNumber: a.target === "SHIPPED" && a.ttnClean ? a.ttnClean : undefined,
    rejectReasonCode: needsReason && a.code ? a.code : undefined,
    rejectReason: needsReason && a.reason.trim() ? a.reason.trim() : undefined,
    restock: needsReason && !(a.shippedReject && a.inTransit) ? a.restock : undefined,
    returnInTransit: a.shippedReject ? a.inTransit : undefined,
  };
}

/** At most this much of a refused parcel's money stays with the shop: the delivery both ways (RefusalFee.java). */
const REFUSAL_FEE_MINOR = 10_000;

/**
 * What stays with the shop when a SHIPPED order is rejected, and what is left to give back. Null — the order has no
 * prepayment now: whether it started with one, only the server's money journal knows.
 */
export function heldMoney(received: number, prepay: number | undefined): { keptMinor: number; backMinor: number } | null {
  if (!prepay || prepay <= 0) return null;
  const keptMinor = Math.min(received, REFUSAL_FEE_MINOR);
  return { keptMinor, backMinor: received - keptMinor };
}
