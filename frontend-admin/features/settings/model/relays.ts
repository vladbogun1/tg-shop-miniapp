import type { Relay, RelayStatus } from "../api";

export interface RelayInfo {
  title: string;
  addressExample: string;
  keyHint: string;
  domainsUrl: string;
  keysUrl: string;
  /** Когда вернётся исчерпанный лимит. */
  limitResets: string;
}

export const RELAY_INFO: Record<Relay, RelayInfo> = {
  RESEND: {
    title: "Resend",
    addressExample: "orders@chisetup.com.ua",
    keyHint: "Начинается с re_. Хватит доступа Sending access.",
    domainsUrl: "https://resend.com/domains",
    keysUrl: "https://resend.com/api-keys",
    limitResets: "Дневной обновляется в полночь по UTC, месячный в начале следующего месяца оплаты.",
  },
  BREVO: {
    title: "Brevo",
    addressExample: "orders@mail.chisetup.com.ua",
    keyHint: "Начинается с xkeysib-. Нужен именно ключ API, а не SMTP.",
    domainsUrl: "https://app.brevo.com/senders/domain/list",
    keysUrl: "https://app.brevo.com/settings/keys/api",
    limitResets: "Он обновляется в полночь по UTC.",
  },
};

/** Порядок отправки, как на сервере. */
export const RELAYS: readonly Relay[] = ["RESEND", "BREVO"];

/** Как уйдёт письмо, которое этот сервис не взял: через следующий рабочий, а после всех с почты магазина. */
export function spareWay(relay: Relay, connected: readonly RelayStatus[]): string {
  const next = RELAYS.slice(RELAYS.indexOf(relay) + 1).find((r) => connected.some((c) => c.relay === r && !c.broken));
  return next ? `через ${RELAY_INFO[next].title}` : "с почты магазина";
}
