/** Записи журнала обновлений: типы из OpenAPI, подписи и раскладка пунктов по видам. */
import type { Schemas } from "@shop/core/api/schemas";

export type ReleaseNote = Schemas["ReleaseNoteDto"];
export type ReleaseItem = Schemas["ReleaseNoteItemDto"];
export type ReleaseKind = ReleaseItem["kind"];
export type ReleaseArea = ReleaseItem["areas"][number];

export const AREA_LABEL: Record<ReleaseArea, string> = {
  ADMIN: "Админка",
  SITE: "Сайт",
  MINI_APP: "Mini App",
  BOT: "Бот",
  INTERNAL: "Внутреннее",
};

const KIND_ORDER: { kind: ReleaseKind; title: string }[] = [
  { kind: "NEW", title: "Новое" },
  { kind: "CHANGED", title: "Изменилось" },
  { kind: "FIXED", title: "Исправлено" },
];

/** Пункты по видам, пустых групп нет; внутреннее — в конце своей группы. */
export function groupItems(items: ReleaseItem[]): { kind: ReleaseKind; title: string; items: ReleaseItem[] }[] {
  const internal = (i: ReleaseItem) => Number(i.areas.every((a) => a === "INTERNAL"));
  return KIND_ORDER.map((g) => ({
    ...g,
    items: items.filter((i) => i.kind === g.kind).sort((a, b) => internal(a) - internal(b)),
  })).filter((g) => g.items.length > 0);
}

/** Где в этом обновлении что-то поменялось — в постоянном порядке, без повторов. */
export function noteAreas(note: ReleaseNote): ReleaseArea[] {
  const used = new Set(note.items.flatMap((i) => i.areas));
  return (Object.keys(AREA_LABEL) as ReleaseArea[]).filter((a) => used.has(a));
}

/** Вторая строка плашки: заголовок последнего обновления, а если пропущено несколько — сколько ещё. */
export function bannerText(count: number, title: string): string {
  return count > 1 ? `${title}. Ещё обновлений: ${count - 1}` : title;
}
