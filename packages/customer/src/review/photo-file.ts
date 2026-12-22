/**
 * Фото с телефона перед отправкой: 12-мегапиксельный снимок на 5–8 МБ по мобильной сети грузится минуту, а магазину
 * нужны ~1600 px. Уменьшаем через `<img>` + canvas (не `createImageBitmap`: в Safari он не учитывает поворот снимка).
 * Не получилось прочитать (HEIC в Chrome) — уходит оригинал, его умеет разобрать сервер.
 */

/** Чуть больше того, что хранит сервер (CustomerPhotos.SIDE = 1600): пережимать он будет сам. */
export const PHOTO_MAX_SIDE = 2048;
/** Небольшой файл подходящего размера не трогаем: повторное сжатие только портит его. */
const SMALL_ENOUGH_BYTES = 1_500_000;
const JPEG_QUALITY = 0.86;

export interface PreparedPhoto {
  file: File;
  /** Браузер умеет показать этот файл — годится для миниатюры до загрузки. */
  viewable: boolean;
}

/** Размер, вписанный в квадрат `max` с сохранением пропорций; меньшее не увеличивается. */
export function fitInto(width: number, height: number, max: number): { width: number; height: number } {
  const scale = Math.min(1, max / Math.max(width, height));
  return { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) };
}

function loadImage(url: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error("not decodable"));
    img.src = url;
  });
}

function toJpeg(img: HTMLImageElement, size: { width: number; height: number }): Promise<Blob | null> {
  const canvas = document.createElement("canvas");
  canvas.width = size.width;
  canvas.height = size.height;
  const ctx = canvas.getContext("2d");
  if (!ctx) return Promise.resolve(null);
  // Прозрачный PNG в JPEG стал бы чёрным.
  ctx.fillStyle = "#ffffff";
  ctx.fillRect(0, 0, size.width, size.height);
  ctx.drawImage(img, 0, 0, size.width, size.height);
  return new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", JPEG_QUALITY));
}

export async function preparePhoto(file: File): Promise<PreparedPhoto> {
  const url = URL.createObjectURL(file);
  try {
    const img = await loadImage(url);
    const size = fitInto(img.naturalWidth, img.naturalHeight, PHOTO_MAX_SIDE);
    if (size.width === img.naturalWidth && file.size <= SMALL_ENOUGH_BYTES) return { file, viewable: true };
    const blob = await toJpeg(img, size);
    if (!blob || blob.size >= file.size) return { file, viewable: true };
    return { file: new File([blob], "photo.jpg", { type: "image/jpeg" }), viewable: true };
  } catch {
    return { file, viewable: false };
  } finally {
    URL.revokeObjectURL(url);
  }
}
