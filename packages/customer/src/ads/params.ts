/** Метка рекламы в адресе страницы. */
export interface AdParams {
  code: string | null;
  ttclid: string | null;
  source: string | null;
}

/** `utm_content` несёт код нашей ссылки, `ttclid` TikTok добавляет к адресу сам. */
const OURS = ["utm_content", "ttclid", "utm_source"] as const;
const ALL = [...OURS, "utm_medium", "utm_campaign", "utm_term"];

/** Метка из строки запроса; null — человек пришёл не с рекламы. */
export function readAdParams(search: string): AdParams | null {
  const q = new URLSearchParams(search);
  const [code, ttclid, source] = OURS.map((k) => q.get(k) || null);
  return code || ttclid || source?.toLowerCase() === "tiktok" ? { code, ttclid, source } : null;
}

/** Только сама метка: её переносит короткая cookie через перенаправление, которое теряет строку запроса. */
export function adParamsQuery(search: string): string | null {
  if (!readAdParams(search)) return null;
  const q = new URLSearchParams(search);
  const kept = new URLSearchParams();
  for (const k of OURS) {
    const v = q.get(k);
    if (v) kept.set(k, v);
  }
  return kept.toString();
}

/** Адрес без метки: скопированная другу ссылка не должна считаться ещё одним переходом с рекламы. */
export function withoutAdParams(search: string): string {
  const q = new URLSearchParams(search);
  for (const k of ALL) q.delete(k);
  const rest = q.toString();
  return rest ? `?${rest}` : "";
}
