/** Место строки на скрине → как положить весь скрин под окошко, чтобы в нём был виден только этот кусок. */
import type { SupplyPlace } from "./types";

/** Доли в `SupplyPlace` — десятитысячные. */
const WHOLE = 10_000;
const PERCENT = 100;
/** Немного вокруг, чтобы строка не упиралась в край. */
const AROUND = 60;
/** Рамку модель ставит на глаз, поэтому на скрине телефона показываем всю ширину и не меньше такой доли её по высоте. */
const LEAST_HEIGHT = 0.42;

export interface Crop {
  /** Ширина окошка к высоте. */
  ratio: number;
  /** Для картинки внутри окошка, в процентах от окошка. */
  width: number;
  left: number;
  top: number;
}

const clamp = (n: number) => Math.min(WHOLE, Math.max(0, n));

export function cropOf(place: SupplyPlace, picture: { width: number; height: number }): Crop | null {
  if (place.right <= place.left || place.bottom <= place.top || picture.width <= 0 || picture.height <= 0) return null;
  const phone = picture.height > picture.width;
  const left = phone ? 0 : clamp(place.left - AROUND);
  const right = phone ? WHOLE : clamp(place.right + AROUND);
  const least = phone ? (LEAST_HEIGHT * picture.width * WHOLE) / picture.height : 0;
  const around = Math.max(AROUND, (least - (place.bottom - place.top)) / 2);
  const top = clamp(place.top - around);
  const bottom = clamp(place.bottom + around);
  const w = right - left;
  const h = bottom - top;
  return {
    ratio: (w * picture.width) / (h * picture.height),
    width: (WHOLE / w) * PERCENT,
    left: (-left / w) * PERCENT,
    top: (-top / h) * PERCENT,
  };
}

/** Отметка на целом скрине, в процентах от картинки. */
export function markOf(place: SupplyPlace) {
  const part = (n: number) => (n / WHOLE) * PERCENT;
  return { left: part(place.left), top: part(place.top), width: part(place.right - place.left), height: part(place.bottom - place.top) };
}
