/** Чистые преобразования раздела «Розетка»: проценты ↔ базисные пункты, подписи режимов и статусов. */
import type { RozetkaMode } from "../api";

export const MARKUP_MAX_PERCENT = 100;
export const COMMISSION_MAX_PERCENT = 50;
/** Комиссия и доплата хранятся в базисных пунктах (сотых долях процента) — это не деньги. */
const BP_PER_PERCENT = 100;

/** 1000 б.п. → «10»; 1050 → «10.5». */
export function percentOf(bp: number): string {
  return String(Math.round(bp) / BP_PER_PERCENT);
}

/** «10», «10,5» → 1000, 1050; пусто, мусор или вне 0…max % → null. */
export function bpOf(input: string, maxPercent = MARKUP_MAX_PERCENT): number | null {
  const s = input.trim().replace(",", ".");
  if (!/^\d+(\.\d{1,2})?$/.test(s)) return null;
  const pct = Number(s);
  if (pct > maxPercent) return null;
  return Math.round(pct * BP_PER_PERCENT);
}

export const MODE_OPTIONS: { value: RozetkaMode; label: string }[] = [
  { value: "OFF", label: "Выключено" },
  { value: "SHADOW", label: "Тень: только читаем" },
];

/** Группы статусов заказа Розетки (`status_group`): 1 — в работе, 2 — успешные, 3 — отменённые. */
export function statusGroupLabel(group: number | null | undefined): string {
  switch (group) {
    case 1:
      return "В работе";
    case 2:
      return "Выполнен";
    case 3:
      return "Отменён";
    default:
      return "—";
  }
}
