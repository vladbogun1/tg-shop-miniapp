/**
 * «Изменить оплату»: что можно выбрать у заказа и что из этого выйдет (получено · онлайн · при получении).
 * Последнее слово за сервером (`PaymentTerms.java`): здесь те же правила, чтобы не предлагать заведомый отказ.
 */
import type { AdminOrderDetail, PaymentTermsMode } from "../api";

/** Меньше этого неоплаченный заказ онлайн не платит: предоплата покрывает доставку в обе стороны. */
export const MIN_ONLINE_MINOR = 10_000;

export type TermsOrder = Pick<
  AdminOrderDetail,
  "status" | "totalMinor" | "receivedMinor" | "prepaymentMinor" | "paid" | "deliveryMethod" | "exchangeOfId" | "refundedMinor" | "balanceOnDelivery"
> & { paymentOnDelivery?: boolean; admin?: { guest?: boolean; archivedAt?: string | null } | null };

export interface TermsChoice {
  mode: PaymentTermsMode;
  /** Введённая сумма, только для CUSTOM. */
  amountMinor: number;
  /** Не доплатит онлайн — посылка уйдёт с наложкой. */
  optional: boolean;
}

export interface TermsPlan {
  receivedMinor: number;
  /** Сколько попросим онлайн. */
  onlineMinor: number;
  /** Сколько останется на почте, если онлайн-часть внесут. */
  onDeliveryMinor: number;
  /** Онлайн-часть можно не вносить. */
  optional: boolean;
  /** Ровно так заказ оплачивается и сейчас. */
  same: boolean;
}

const received = (o: TermsOrder) => Math.max(0, o.receivedMinor);

export function restMinor(o: TermsOrder): number {
  return Math.max(0, o.totalMinor - received(o));
}

/** Кнопка видна, пока заказ не отправлен и в нём есть что доплатить; обмен и возвраты считаются иначе. */
export function canChangeTerms(o: TermsOrder): boolean {
  const open = (o.status === "NEW" || o.status === "APPROVED") && !o.admin?.archivedAt;
  return open && !o.exchangeOfId && !(o.refundedMinor ?? 0) && restMinor(o) > 0;
}

export function termsModes(o: TermsOrder): PaymentTermsMode[] {
  return o.deliveryMethod === "PICKUP" ? ["FULL"] : ["FULL", "CUSTOM", "REST_ON_DELIVERY"];
}

/** «По желанию» — только оплаченному предоплатой заказу с доставкой; гость платит онлайн обязательно. */
export function mayBeOptional(o: TermsOrder): boolean {
  return o.paid && received(o) > 0 && !o.admin?.guest && o.deliveryMethod !== "PICKUP";
}

/** Наименьшая сумма для CUSTOM: после предоплаты — любая, без неё — предоплата. */
export function leastCustomMinor(o: TermsOrder): number {
  return received(o) > 0 ? 1 : Math.min(MIN_ONLINE_MINOR, restMinor(o));
}

/** null — сумма не введена или не подходит. */
export function termsPlan(o: TermsOrder, choice: TermsChoice): TermsPlan | null {
  const rest = restMinor(o);
  const online = onlineMinor(o, choice);
  if (choice.mode === "CUSTOM" && (online < leastCustomMinor(o) || online > rest)) return null;
  const optional = choice.optional && choice.mode !== "REST_ON_DELIVERY" && mayBeOptional(o);
  const prepayment = online >= rest ? 0 : received(o) + online;
  return {
    receivedMinor: received(o),
    onlineMinor: online,
    onDeliveryMinor: rest - online,
    optional,
    same: !o.paymentOnDelivery && prepayment === currentPrepayment(o) && optional === !!o.balanceOnDelivery,
  };
}

function onlineMinor(o: TermsOrder, { mode, amountMinor }: TermsChoice): number {
  if (mode === "FULL") return restMinor(o);
  if (mode === "CUSTOM") return amountMinor;
  return received(o) > 0 ? 0 : Math.min(MIN_ONLINE_MINOR, restMinor(o));
}

/** Предоплата не меньше суммы заказа — это и есть полная оплата. */
function currentPrepayment(o: TermsOrder): number {
  return o.prepaymentMinor >= o.totalMinor ? 0 : o.prepaymentMinor;
}
