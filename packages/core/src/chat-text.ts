/**
 * Текст сообщения чата → куски с которыми можно что-то сделать: скопировать (IBAN, карта, ТТН, код…), открыть
 * (ссылка), перейти (номер заказа). Чистая функция: Mini App, сайт и админка только рисуют результат, поэтому
 * старые сообщения тоже становятся «живыми», а менеджер печатает как раньше.
 *
 * Правило: ничего не теряется — строки, склеенные из `raw` всех кусков, дают исходный текст (есть тест).
 * Номера проверяются контрольной суммой (IBAN mod 97, карта — Луна): случайный набор цифр остаётся текстом.
 * Lookbehind запрещён (docs/BROWSER-SUPPORT.md), `\b` не знает кириллицу — границы проверяет `isolated`.
 */

export type CopyKind = "iban" | "card" | "ttn" | "taxId" | "phone" | "recipient" | "purpose" | "promo" | "code";

export interface TextToken {
  type: "text";
  raw: string;
}
export interface CopyToken {
  type: "copy";
  raw: string;
  kind: CopyKind;
  /** Что уходит в буфер: номера без пробелов. */
  value: string;
}
export interface LinkToken {
  type: "link";
  raw: string;
  url: string;
  /** Slug товара, если это ссылка на товар магазина. */
  product: string | null;
}
export interface OrderToken {
  type: "order";
  raw: string;
  /** Первые 8 знаков номера заказа, строчными. */
  short: string;
}
export type ChatToken = TextToken | CopyToken | LinkToken | OrderToken;

type Found = { offset: number; token: Exclude<ChatToken, TextToken> } | null;

interface Matcher {
  re: RegExp;
  make: (m: RegExpExecArray) => Found;
}

const digits = (s: string): string => s.replace(/\D/g, "");

/** IBAN: перенос первых 4 знаков в конец, буквы → числа, остаток от деления на 97 равен 1. */
export function isValidIban(iban: string): boolean {
  if (!/^[A-Z]{2}\d{2}[A-Z0-9]{11,30}$/.test(iban)) return false;
  let rest = 0;
  for (const ch of iban.slice(4) + iban.slice(0, 4)) {
    const n = parseInt(ch, 36);
    rest = (rest * (n > 9 ? 100 : 10) + n) % 97;
  }
  return rest === 1;
}

/** Номер карты: алгоритм Луна. */
export function isValidCard(card: string): boolean {
  if (!/^\d{16}$/.test(card) || /^0+$/.test(card)) return false;
  let sum = 0;
  for (let i = 0; i < 16; i++) {
    const d = Number(card[i]) * (i % 2 === 0 ? 2 : 1);
    sum += d > 9 ? d - 9 : d;
  }
  return sum % 10 === 0;
}

const copy = (kind: CopyKind, raw: string, value: string, offset = 0): Found => ({
  offset,
  token: { type: "copy", raw, kind, value },
});

const PRODUCT_PATH = /^\/(?:(?:ru|en|uk)\/)?product\/([a-z0-9-]+)\/?$/i;

function productSlug(url: URL): string | null {
  // demo. и admin. — другие стенды: у них свои товары.
  if (!/^(www\.|app\.)?chisetup\.com\.ua$/i.test(url.hostname)) return null;
  return PRODUCT_PATH.exec(url.pathname)?.[1] ?? null;
}

/** Знаки препинания после ссылки — не её часть; «)» оставляем, только если она закрывает «(» внутри ссылки. */
function trimUrl(raw: string): string {
  let s = raw.replace(/[.,;:!?»”"'…]+$/, "");
  while (s.endsWith(")") && !s.includes("(")) s = s.slice(0, -1).replace(/[.,;:!?]+$/, "");
  return s;
}

function link(m: RegExpExecArray): Found {
  // Без https:// — не конец почты («info@…») и не конец другого адреса («demo.…»).
  if (/[@./_-]/.test(m.input[m.index - 1] ?? "")) return null;
  const raw = trimUrl(m[0]);
  try {
    const url = new URL(/^https?:/i.test(raw) ? raw : `https://${raw}`);
    if (url.protocol !== "https:" && url.protocol !== "http:") return null;
    return { offset: 0, token: { type: "link", raw, url: url.href, product: productSlug(url) } };
  } catch {
    return null;
  }
}

const order = (m: RegExpExecArray): Found => ({
  offset: m[0].length - m[1].length,
  token: { type: "order", raw: m[1], short: m[1].replace("#", "").toLowerCase() },
});

/** По порядку: каждый следующий смотрит только на текст, который не забрали предыдущие. */
const MATCHERS: Matcher[] = [
  { re: /https?:\/\/[^\s<>]+/gi, make: link },
  { re: /(?:(?:www|app)\.)?chisetup\.com\.ua(?:\/[^\s<>]*)?|t\.me\/[^\s<>]+/gi, make: link },
  {
    re: /UA[ \u00a0]?\d{2}(?:[ \u00a0]?\d){25}/gi,
    make: (m) => {
      const value = m[0].replace(/\s/g, "").toUpperCase();
      return isValidIban(value) ? copy("iban", m[0], value) : null;
    },
  },
  {
    re: /\d{4}(?:[ \u00a0-]?\d{4}){3}/g,
    make: (m) => (isValidCard(digits(m[0])) ? copy("card", m[0], digits(m[0])) : null),
  },
  // Без дефиса между цифрами: «2026-12-28 2026-12-30» — даты, а не ТТН.
  { re: /(?:20|59)(?:[ \u00a0]?\d){12}/g, make: (m) => copy("ttn", m[0], digits(m[0])) },
  {
    // «067…», «+38 (067) …» и «+380 (67) …».
    re: /(?:\+?38[ \u00a0-]?0[ \u00a0-]?\(?\d{2}\)?|(?:\+?38[ \u00a0-]?)?\(?0\d{2}\)?)(?:[ \u00a0-]?\d){7}/g,
    make: (m) => copy("phone", m[0], (m[0].startsWith("+") ? "+" : "") + digits(m[0])),
  },
  { re: /(#[0-9a-f]{8})/gi, make: order },
  { re: /(?:замовлен|заказ|order)[а-яіїєa-z]*[\s:№-]{1,4}([0-9a-f]{8})/gi, make: order },
  {
    re: /промо-?код[а-яіїє]*[\s:«"-]{1,4}([A-Z0-9][A-Z0-9_-]{3,63})/gi,
    // Код магазина — заглавные латинские и цифры; «промокод знижка» и «промокод 1000 грн» кодом не считаем.
    make: (m) => (m[1] === m[1].toUpperCase() && /[A-Z]/.test(m[1]) ? copy("promo", m[1], m[1], m[0].length - m[1].length) : null),
  },
];

const WORDISH = /[0-9A-Za-z_А-Яа-яІіЇїЄєҐґЁё]/;

/** Кусок не вырезан из середины числа или слова. */
function isolated(text: string, from: number, to: number): boolean {
  return !(from > 0 && WORDISH.test(text[from - 1])) && !(to < text.length && WORDISH.test(text[to]));
}

function splitText(raw: string, { re, make }: Matcher): ChatToken[] {
  const out: ChatToken[] = [];
  let done = 0;
  re.lastIndex = 0;
  for (let m = re.exec(raw); m; m = re.exec(raw)) {
    const found = make(m);
    const from = found ? m.index + found.offset : m.index;
    const to = found ? from + found.token.raw.length : from;
    if (!found || !isolated(raw, from, to)) {
      re.lastIndex = m.index + 1;
      continue;
    }
    if (from > done) out.push({ type: "text", raw: raw.slice(done, from) });
    out.push(found.token);
    done = to;
    re.lastIndex = to;
  }
  if (done < raw.length) out.push({ type: "text", raw: raw.slice(done) });
  return out;
}

function parseLine(line: string): ChatToken[] {
  let tokens: ChatToken[] = line ? [{ type: "text", raw: line }] : [];
  for (const matcher of MATCHERS) {
    tokens = tokens.flatMap((t) => (t.type === "text" ? splitText(t.raw, matcher) : [t]));
  }
  return tokens;
}

/** Подписи реквизитов — так их пишет шаблон магазина и так их копируют из приложений банков. */
const LABELS: [CopyKind, RegExp][] = [
  ["iban", /^(iban|р\/р|рахунок|номер рахунку|расч[её]тный сч[её]т|номер сч[её]та)$/i],
  ["card", /^(картка|карта|номер картки|номер карты)$/i],
  ["ttn", /^(ттн|номер ттн)$/i],
  ["recipient", /^(отримувач|одержувач|получатель)$/i],
  ["taxId", /^(рнокпп|ипн|іпн|инн|єдрпоу|едрпоу|код отримувача|код получателя)(\s*[/(]\s*(рнокпп|ипн|іпн|инн|єдрпоу|едрпоу)\)?)?$/i],
  ["purpose", /^(призначення|назначение)( платежу| платежа)?$/i],
];

function labelKind(text: string): CopyKind | null {
  const s = text.replace(/^[^0-9A-Za-zА-Яа-яІіЇїЄєҐґЁё]+/, "").replace(/[\s:–—-]+$/, "");
  return LABELS.find(([, re]) => re.test(s))?.[0] ?? null;
}

const rawOf = (tokens: ChatToken[]): string => tokens.map((t) => t.raw).join("");
const isFiller = (line: ChatToken[]): boolean => /^[\s–—-]*$/.test(rawOf(line));
const plain = (line: ChatToken[]): boolean => line.every((t) => t.type === "text");
const MAX_VALUE = 200;
/** Назначение платежа копируют целиком, даже если в нём номер заказа или ТТН; у остальных подписей — только текст. */
const whole = (line: ChatToken[], kind: CopyKind): boolean => plain(line) || (kind === "purpose" && line.every((t) => t.type !== "link"));

/** Значение по подписи: код — 8 или 10 цифр, получатель и назначение — строка как есть. */
function labelledValue(kind: CopyKind, raw: string): CopyToken | null {
  if (kind === "taxId") return /^(\d{8}|\d{10})$/.test(raw) ? { type: "copy", raw, kind, value: raw } : null;
  if (kind !== "recipient" && kind !== "purpose") return null;
  return raw.length >= 3 && raw.length <= MAX_VALUE ? { type: "copy", raw, kind, value: raw } : null;
}

function wrapValue(prefix: string, rest: string, kind: CopyKind): ChatToken[] | null {
  const value = rest.trim();
  const token = labelledValue(kind, value);
  if (!token) return null;
  const at = prefix.length + rest.indexOf(value);
  const all = prefix + rest;
  const out: ChatToken[] = [];
  if (at > 0) out.push({ type: "text", raw: all.slice(0, at) });
  out.push(token);
  if (at + value.length < all.length) out.push({ type: "text", raw: all.slice(at + value.length) });
  return out;
}

/** «Подпись: значение» в одной строке. */
function labelledLine(line: ChatToken[]): ChatToken[] | null {
  const m = /^([^:–—-]{3,40}(?::|\s[–—-]\s))(.+)$/.exec(rawOf(line));
  const kind = m && labelKind(m[1]);
  return m && kind && whole(line, kind) ? wrapValue(m[1], m[2], kind) : null;
}

/** Строка-значение, для которой подпись стоит строкой выше (вставка из приложения банка). */
const nextValueLine = (lines: ChatToken[][], from: number): number => {
  for (let j = from; j < lines.length && j < from + 3; j++) if (!isFiller(lines[j])) return j;
  return -1;
};

function applyLabels(lines: ChatToken[][]): void {
  for (let i = 0; i < lines.length; i++) {
    const same = labelledLine(lines[i]);
    if (same) {
      lines[i] = same;
      continue;
    }
    const kind = plain(lines[i]) ? labelKind(rawOf(lines[i])) : null;
    const j = kind ? nextValueLine(lines, i + 1) : -1;
    if (!kind || j < 0 || !whole(lines[j], kind) || labelKind(rawOf(lines[j]))) continue;
    lines[j] = wrapValue("", rawOf(lines[j]), kind) ?? lines[j];
  }
  // Сообщение из одного 10-значного числа — код получателя, который менеджер шлёт отдельно.
  const only = lines.filter((l) => !isFiller(l));
  if (only.length !== 1 || !plain(only[0])) return;
  const raw = rawOf(only[0]).trim();
  if (/^\d{10}$/.test(raw)) lines[lines.indexOf(only[0])] = [{ type: "copy", raw: rawOf(only[0]), kind: "code", value: raw }];
}

/** Строки сообщения, каждая — список кусков. */
export function parseChatText(text: string): ChatToken[][] {
  const lines = text.split("\n").map(parseLine);
  applyLabels(lines);
  return lines;
}

// ── Раскладка: что показать строкой-кнопкой, что карточкой, что осталось текстом ──

export type ChatBlock =
  | { type: "text"; tokens: ChatToken[] }
  /** Одно значение на строке: подпись (как написал автор) + значение на всю ширину. */
  | { type: "row"; label: string | null; token: CopyToken }
  | { type: "product"; link: LinkToken };

const MAX_LABEL = 40;
const LABEL_END = /(^|[^а-яіїєґa-z])(ттн|iban|картка|карта|номер|тел|телефон|код|промо-?код|рахунок|єдрпоу|едрпоу|рнокпп|іпн|инн)$/i;

function rowOf(line: ChatToken[]): { label: string | null; token: CopyToken } | null {
  const at = line.findIndex((t) => t.type === "copy");
  const token = line[at];
  if (!token || token.type !== "copy") return null;
  const before = line.slice(0, at);
  if (!plain(before) || !/^[\s.,;!)]*$/.test(rawOf(line.slice(at + 1)))) return null;
  const lead = rawOf(before).trim();
  // «Имя Фамилия 067…» — это предложение, а не подпись: имя не должно уехать в мелкую строку.
  if (lead && !/[:–—-]$/.test(lead) && !LABEL_END.test(lead)) return null;
  const label = lead.replace(/[\s:–—-]+$/, "");
  return label.length <= MAX_LABEL ? { label: label || null, token } : null;
}

/** Блоки сообщения. Подпись на отдельной строке переезжает в строку-кнопку, пустые строки вокруг неё убираем. */
export function chatBlocks(text: string): ChatBlock[] {
  const out: ChatBlock[] = [];
  let pending: ChatToken[][] = [];
  const flush = () => {
    while (pending.length && isFiller(pending[0])) pending.shift();
    while (pending.length && isFiller(pending[pending.length - 1])) pending.pop();
    const tokens = pending.flatMap((l, i): ChatToken[] => (i ? [{ type: "text", raw: "\n" }, ...l] : l));
    if (tokens.length) out.push({ type: "text", tokens });
    pending = [];
  };
  /** Забирает подпись, стоящую последней непустой строкой перед значением. */
  const takeLabel = (): string | null => {
    let i = pending.length - 1;
    while (i >= 0 && isFiller(pending[i])) i--;
    if (i < 0 || !plain(pending[i]) || !labelKind(rawOf(pending[i]))) return null;
    const label = rawOf(pending[i]).trim().replace(/[\s:–—-]+$/, "");
    pending = pending.slice(0, i);
    return label;
  };
  for (const line of parseChatText(text)) {
    const row = rowOf(line);
    if (row) {
      const label = row.label ?? takeLabel();
      flush();
      out.push({ type: "row", label, token: row.token });
      continue;
    }
    const products = line.filter((t): t is LinkToken => t.type === "link" && !!t.product);
    const alone = products.length === 1 && isFiller(line.filter((t) => t !== products[0]));
    if (!alone) pending.push(line);
    if (products.length) {
      flush();
      for (const l of products) out.push({ type: "product", link: l });
    }
  }
  flush();
  return out;
}

/** Есть ли в тексте номер заказа — тогда (и только тогда) стоит спросить список заказов. */
export const hasOrderRef = (blocks: ChatBlock[]): boolean =>
  blocks.some((b) => b.type === "text" && b.tokens.some((t) => t.type === "order"));

/** Единственный заказ с таким началом номера; ни одного или несколько → null (ссылку не ставим). */
export function findOrderByShort<O extends { id: string }>(orders: O[] | undefined, short: string): O | null {
  const hits = (orders ?? []).filter((o) => o.id.toLowerCase().startsWith(short));
  return hits.length === 1 ? hits[0] : null;
}
