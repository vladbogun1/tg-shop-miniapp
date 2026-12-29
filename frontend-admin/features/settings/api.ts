import type { Schemas } from "@shop/core/api/schemas";
import { apiDelete, apiGet, apiPost, apiPut } from "@/lib/http";

export type SettingType = "INT" | "BOOL" | "STRING" | "TEXT" | "SELECT";
export type SettingValue = number | boolean | string;
export type SettingOption = Schemas["SettingsSettingDefinitionOption"];

/** В OpenAPI тип и значения — `string`/`unknown`; здесь сужены до того, что отдаёт бэкенд (SettingType, SettingValue). */
export type SettingItem = Omit<Schemas["SettingItemDto"], "type" | "value" | "defaultValue" | "subgroup"> & {
  type: SettingType;
  value: SettingValue;
  defaultValue: SettingValue;
  /** Вкладка внутри большой группы (Новая Почта: checkout/ttn/boxes/tracking); у остальных групп null. */
  subgroup?: string | null;
};
export type SettingsGroup = Schemas["SettingsGroupDto"];
export type SettingsResponse = { groups: SettingsGroup[]; items: SettingItem[] };
/** Пустые поля сервер шлёт как null (в OpenAPI они без `| null`). */
export type ResendStatus = Omit<Schemas["MailResendAccountView"], "problem" | "problemText" | "problemAt" | "usage"> & {
  /** Почему Resend не взял последнее письмо; null — взял. */
  problem: "QUOTA" | "KEY" | "DOMAIN" | "OTHER" | null;
  problemText: string | null;
  problemAt: string | null;
  /** Сколько писем дневного лимита ушло; null — Resend этого не сообщил. */
  usage: Schemas["UsedToday"] | null;
};
export type MailStatus = Omit<Schemas["MailMailerStatus"], "from" | "source" | "lastError" | "lastSentAt" | "resend"> & {
  from: string | null;
  /** Откуда ящик: вписан в админке, задан на сервере (MAIL_*) или нигде. */
  source: "ADMIN" | "SERVER" | null;
  lastError: string | null;
  lastSentAt: string | null;
  /** Основной путь писем; null — не подключён, письма идут с ящика магазина. */
  resend: ResendStatus | null;
};
export type MailSent = Omit<Schemas["MailMailerSent"], "error"> & { error: string | null };
export type SystemInfo = Schemas["SystemInfoDto"];

export const settingsApi = {
  list: () => apiGet<Schemas["SettingsResponse"]>("/api/admin/settings").then((r) => r as SettingsResponse),
  /** `null` — сбросить ключ к значению по умолчанию. Всё или ничего на сервере. */
  save: (values: Record<string, SettingValue | null>) =>
    apiPut<Schemas["SettingsResponse"]>("/api/admin/settings", { values }).then((r) => r as SettingsResponse),
  /** Почта магазина: настроена ли, очередь, последняя ошибка. */
  mail: () => apiGet<MailStatus>("/api/admin/mail"),
  /** Подключить ящик: сервер сначала входит в почту и сохраняет пароль, только если его приняли. */
  mailConnect: (body: { address: string; password: string }) => apiPut<MailStatus>("/api/admin/mail", body),
  mailDisconnect: () => apiDelete<MailStatus>("/api/admin/mail"),
  /** Подключить Resend: сервер сначала отправляет через него письмо на ящик магазина. */
  resendConnect: (body: { address: string; key: string }) => apiPut<MailStatus>("/api/admin/mail/resend", body),
  resendDisconnect: () => apiDelete<MailStatus>("/api/admin/mail/resend"),
  /** Тестовое письмо на ящик магазина; ответ — что сказал почтовый сервер. */
  mailTest: () => apiPost<MailSent>("/api/admin/mail/test", {}),
  system: () => apiGet<SystemInfo>("/api/admin/settings/system"),
};
