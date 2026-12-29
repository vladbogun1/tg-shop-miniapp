import { PREORDERS_PATH, fetchWithToken } from "./api";

/**
 * Скачать CSV ждущих (всех или по товару/варианту). Файл отдаётся только с токеном,
 * поэтому через fetch + blob, а не ссылкой.
 */
export async function downloadSubscribersCsv(scope: { productId?: string; variantId?: string | null }): Promise<void> {
  const q = new URLSearchParams();
  if (scope.productId) q.set("productId", scope.productId);
  if (scope.variantId) q.set("variantId", scope.variantId);
  const qs = q.toString();
  const res = await fetchWithToken(`${PREORDERS_PATH}/subscribers.csv${qs ? `?${qs}` : ""}`);
  if (!res.ok) throw new Error(res.status === 404 ? "Выгрузка пока недоступна на сервере" : res.status === 403 ? "Недостаточно прав" : "Не удалось скачать CSV");
  const name = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(res.headers.get("Content-Disposition") ?? "")?.[1];
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement("a");
  a.href = url;
  a.download = name ? decodeURIComponent(name) : "ozhidayut.csv";
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}
