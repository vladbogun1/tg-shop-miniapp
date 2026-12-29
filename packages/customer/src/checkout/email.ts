/**
 * E-mail покупателя, который заказывает без входа: быстрая проверка в форме (правило сервера — mail.domain.Letter) и
 * подсказка опечатки в домене. Письмо — единственный путь обратно к заказу, поэтому «gmial.com» ловим до отправки.
 */
const ADDRESS = /^[a-z0-9._%+'-]{1,64}@(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,24}$/;

export function normalEmail(raw: string): string {
  return raw.trim().toLowerCase();
}

export function isEmail(raw: string): boolean {
  return ADDRESS.test(normalEmail(raw));
}

/** Куда чаще всего пишут; короткие домены (i.ua) не предлагаем: до них «одна буква» от чего угодно. */
const POPULAR = ["gmail.com", "ukr.net", "icloud.com", "outlook.com", "hotmail.com", "yahoo.com", "meta.ua", "proton.me"];
/** Настоящие домены, похожие на популярные. */
const REAL = new Set(["mail.com", "email.com", "ymail.com", "i.ua", "gmx.com"]);

/** Одна вставка, удаление, замена или перестановка соседних букв. */
function oneTypoApart(a: string, b: string): boolean {
  if (a === b || Math.abs(a.length - b.length) > 1) return false;
  let i = 0;
  while (i < a.length && a[i] === b[i]) i++;
  if (a.length === b.length) {
    if (a.slice(i + 1) === b.slice(i + 1)) return true;
    return a[i] === b[i + 1] && a[i + 1] === b[i] && a.slice(i + 2) === b.slice(i + 2);
  }
  return a.length > b.length ? a.slice(i + 1) === b.slice(i) : a.slice(i) === b.slice(i + 1);
}

/** Адрес с исправленным доменом, если в нём похожа опечатка; иначе null. */
export function emailSuggestion(raw: string): string | null {
  const email = normalEmail(raw);
  const at = email.lastIndexOf("@");
  if (at < 1) return null;
  const domain = email.slice(at + 1);
  if (REAL.has(domain) || POPULAR.includes(domain)) return null;
  const fixed = POPULAR.find((p) => oneTypoApart(domain, p));
  return fixed ? `${email.slice(0, at)}@${fixed}` : null;
}
