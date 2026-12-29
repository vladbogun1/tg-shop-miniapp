import { nowMs } from "@shop/core/time";
import type { SubStatus } from "./types";

type Tone = "neutral" | "accent" | "ok" | "warn" | "danger" | "info";

export const SUB_STATUS_LABEL: Record<SubStatus, string> = {
  WAITING: "Ждёт",
  HELD: "Бронь",
  NOTIFIED: "Уведомлён",
  BOUGHT: "Купил",
  EXPIRED: "Бронь сгорела",
  CANCELLED: "Вышел",
};
export const SUB_STATUS_TONE: Record<SubStatus, Tone> = {
  WAITING: "info",
  HELD: "accent",
  NOTIFIED: "warn",
  BOUGHT: "ok",
  EXPIRED: "danger",
  CANCELLED: "neutral",
};
export const isLiveSub = (s: SubStatus) => s === "WAITING" || s === "HELD" || s === "NOTIFIED";

export function sourceLabel(s: string | null | undefined): string {
  const v = (s ?? "").toUpperCase();
  if (v === "WEB" || v === "SITE") return "сайт";
  if (v === "MINIAPP" || v === "MINI_APP" || v === "TG") return "Mini App";
  return s ?? "—";
}

export function lineTitle(title: string, variantName: string | null | undefined): string {
  return variantName ? `${title} · ${variantName}` : title;
}

const MONTHS = ["января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря"];
/** «2026-11-20» → «20 ноября» (год — только если не текущий). */
export function fmtDay(iso: string | null | undefined): string {
  if (!iso) return "";
  const [y, m, d] = iso.split("-").map(Number);
  if (!y || !m || !d) return iso;
  const cur = new Date(nowMs()).getFullYear();
  return `${d} ${MONTHS[m - 1]}${y !== cur ? ` ${y}` : ""}`;
}
