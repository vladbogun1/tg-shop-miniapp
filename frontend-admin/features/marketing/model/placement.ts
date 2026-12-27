/** Где размещена ссылка: подписи и подсказка, куда её вставить. Новое место — одна строка здесь (и в AdPlacement на бэкенде). */
import type { AdLocale, AdPlacement, AdTarget } from "./types";

interface PlacementInfo {
  label: string;
  /** За показы платят: без внесённого расхода вывод сделать нельзя. */
  paid: boolean;
  /** Что сделать с готовой ссылкой. */
  paste: string;
}

export const PLACEMENT: Record<AdPlacement, PlacementInfo> = {
  TIKTOK_PROMOTE: {
    label: "TikTok · Продвижение",
    paid: true,
    paste: "В TikTok откройте «Продвижение» ролика → цель «Больше посещений сайта» → вставьте ссылку в поле «Сайт».",
  },
  TIKTOK_ADS: { label: "TikTok · Ads Manager", paid: true, paste: "В Ads Manager на шаге «Объявление» вставьте ссылку в поле «URL-адрес»." },
  TIKTOK_PROFILE: { label: "TikTok · Шапка профиля", paid: false, paste: "В TikTok: «Изменить профиль» → «Сайт» → вставьте ссылку." },
  INSTAGRAM_ADS: { label: "Instagram · Реклама", paid: true, paste: "При создании рекламы вставьте ссылку в поле «Сайт»." },
  INSTAGRAM_PROFILE: { label: "Instagram · Шапка профиля", paid: false, paste: "В Instagram: «Редактировать профиль» → «Ссылки» → вставьте ссылку." },
  INSTAGRAM_STORY: { label: "Instagram · История", paid: false, paste: "В истории добавьте стикер «Ссылка» и вставьте адрес." },
  TELEGRAM_POST: { label: "Telegram · Пост", paid: false, paste: "Вставьте ссылку в пост или кнопку. Она открывает магазин прямо в Telegram." },
  QR: { label: "QR-код", paid: false, paste: "Скачайте QR-код и напечатайте его на флаере или вкладыше." },
  OTHER: { label: "Другое (блогер, форум)", paid: true, paste: "Отправьте ссылку тому, кто её разместит. Менять в ней ничего нельзя." },
};

export const PLACEMENT_OPTIONS = (Object.keys(PLACEMENT) as AdPlacement[]).map((value) => ({ value, label: PLACEMENT[value].label }));

/** Telegram-ссылка ведёт в Mini App: у него нет страниц разделов и поиска по адресу, а язык покупатель выбирает сам. */
export const opensMiniApp = (p: AdPlacement) => p === "TELEGRAM_POST";

export const TARGET_OPTIONS: { value: AdTarget; label: string }[] = [
  { value: "PRODUCT", label: "Товар" },
  { value: "CATEGORY", label: "Раздел" },
  { value: "SEARCH", label: "Поиск" },
  { value: "HOME", label: "Главная" },
];

export function targetOptions(p: AdPlacement) {
  return opensMiniApp(p) ? TARGET_OPTIONS.filter((o) => o.value === "PRODUCT" || o.value === "HOME") : TARGET_OPTIONS;
}

export const LOCALE_OPTIONS: { value: AdLocale; label: string }[] = [
  { value: "uk", label: "Українська" },
  { value: "ru", label: "Русский" },
  { value: "en", label: "English" },
];
