/** Ссылка на снимок нужного размера; `fit` — целиком, без обрезки. */
export type PhotoSrc = (key: string, size: number, fit: boolean) => string;

export interface PhotoStripTexts {
  /** «Фото 2 из 4» */
  photo: (n: number, total: number) => string;
  close: string;
  prev: string;
  next: string;
}
