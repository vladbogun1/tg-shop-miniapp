/** Фото черновика отзыва: список и переходы без React — загрузка идёт параллельно, а ответы приходят вразнобой. */
import type { ReviewPhoto } from "@shop/core/types";

/** Сколько фото у одного отзыва (сервер: ReviewPhoto.MAX_PER_REVIEW). */
export const REVIEW_MAX_PHOTOS = 5;

export interface DraftPhoto {
  /** Ключ списка на экране; серверный id появляется в `photo`. */
  id: string;
  /** Чей это снимок, когда на экране несколько отзывов сразу. */
  owner?: string;
  file: File;
  /** blob:-ссылка миниатюры; null — браузер не умеет показать файл (HEIC), до загрузки вместо неё значок. */
  preview: string | null;
  status: "uploading" | "ready" | "failed";
  /** Доля отправленного, 0…1. */
  progress: number;
  /** Загруженное фото — есть только у `ready`. */
  photo: ReviewPhoto | null;
}

export type DraftPhotoPatch = Partial<Pick<DraftPhoto, "file" | "preview" | "status" | "progress" | "photo">>;

/** Меняет одно фото; убранного с экрана уже нет — его поздний ответ ничего не делает. */
export function patchDraft(list: DraftPhoto[], id: string, patch: DraftPhotoPatch): DraftPhoto[] {
  return list.map((p) => (p.id === id ? { ...p, ...patch } : p));
}

/** Сколько выбранных файлов ещё поместится; `taken` — уже прикреплённые к отзыву на сервере. */
export function roomFor(list: DraftPhoto[], taken: number): number {
  return Math.max(0, REVIEW_MAX_PHOTOS - taken - list.length);
}

/** Id загруженных фото в порядке показа. */
export function readyIds(list: DraftPhoto[]): number[] {
  return list.flatMap((p) => (p.photo ? [p.photo.id] : []));
}

/** Пока хоть одно фото грузится или не загрузилось, отправлять рано: отзыв ушёл бы без него и с меньшим бонусом. */
export function allReady(list: DraftPhoto[]): boolean {
  return list.every((p) => p.status === "ready");
}
