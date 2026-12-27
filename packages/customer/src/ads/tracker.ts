/**
 * Переход с рекламы в этом браузере: запомнить его и сообщать серверу, что было дальше (вход, оформление,
 * просмотры и корзина). От событий TikTok можно отказаться на странице «Конфиденциальность». Ни одна ошибка отсюда не выходит: реклама не должна мешать покупке. Одинаково у сайта и Mini App,
 * отличается только `api`.
 */
import { localStore } from "@shop/core/storage";
import { storageCell } from "@shop/core/storage-cell";
import { nowMs } from "@shop/core/time";
import type { AdOpen, AdOpened, AdsApi, AdUpdate } from "./api";

interface AdVisit {
  id: string | null;
  at: number;
  /** Сервер шлёт события TikTok по этому переходу. */
  events: boolean;
  /** Переход уже привязан к вошедшему покупателю. */
  claimed?: boolean;
  /** Сервер не ответил: переход ещё не записан, повторить. */
  pending?: AdOpen;
}

/** Столько же живёт переход на сервере (AdTouch): позже заказ рекламе не засчитывается. */
const LIFETIME_MS = 7 * 24 * 60 * 60_000;

/** Ячейки отдельно: ответ про TikTok действует и для следующих переходов. «0» — отказ, пусто — не отвечал. */
export const adVisitCell = storageCell(localStore, "mx-ad-v1");
export const adConsentCell = storageCell(localStore, "mx-ad-consent");
/** Переходы, по которым TikTok могли сообщить: отказ обязан дойти до каждого, даже через неделю и после сбоя сети. */
export const adToldCell = storageCell(localStore, "mx-ad-told");
const MAX_TOLD = 30;

function told(): string[] {
  const raw = adToldCell.read();
  return raw ? raw.split(",") : [];
}
const saveTold = (ids: string[]) => adToldCell.write(ids.length ? [...new Set(ids)].slice(-MAX_TOLD).join(",") : null);

function parseVisit(raw: string | null): AdVisit | null {
  if (!raw) return null;
  try {
    const v = JSON.parse(raw) as AdVisit;
    return typeof v.at === "number" && nowMs() - v.at < LIFETIME_MS ? v : null;
  } catch {
    return null;
  }
}

const NONE: AdVisit = { id: null, at: 0, events: false };

/** Тот же переход (обновили страницу) сохраняет, что о нём известно; новый начинается с чистого листа. */
function recorded(id: string, events: boolean, before: AdVisit): AdVisit {
  return before.id === id ? { ...before, events: before.events || events, pending: undefined } : { id, at: nowMs(), events };
}

export interface AdTracker {
  /** Человек пришёл с рекламы. Ответ сервера; null — не вышло (повторится при следующем сообщении). */
  open(from: AdOpen): Promise<AdOpened | null>;
  /** Начат вход через бота: переход достанется тому, кто его подтвердит. */
  login(loginId: string): void;
  /** Покупатель вошёл в этом браузере. */
  claim(): void;
  checkout(): void;
  /** Открытый товар; null — страница закрыта. */
  view(productId: string | null): void;
  cart(productId: string): void;
  consent(granted: boolean): void;
  /** При каждом открытии магазина: досказать то, что не дошло, и убрать просроченное. */
  resume(): void;
}

export function createAdTracker(api: AdsApi): AdTracker {
  let opening: Promise<AdOpened | null> | null = null;
  let product: string | null = null;
  let answers: Promise<void> = Promise.resolve();
  const visit = () => parseVisit(adVisitCell.read());
  const save = (v: AdVisit) => adVisitCell.write(JSON.stringify(v));
  const refused = () => adConsentCell.read() === "0";
  const allowed = () => !refused() && visit()?.events === true;

  /** Ключ перехода, когда он появится: сообщения, отправленные раньше ответа, не теряются. */
  async function touchId(): Promise<string | null> {
    if (opening) await opening;
    const v = visit();
    if (v?.pending) await (opening ?? open(v.pending));
    return visit()?.id ?? null;
  }

  async function send(body: AdUpdate): Promise<boolean> {
    try {
      const id = await touchId();
      if (!id) return false;
      await api.update(id, body);
      return true;
    } catch {
      return false;
    }
  }

  const viewed = () => {
    if (product && allowed()) void send({ event: "VIEW", productId: product });
  };

  async function request(from: AdOpen): Promise<AdOpened | null> {
    const before = visit() ?? NONE;
    try {
      const res = await api.open({ ...from, previous: before.id ?? undefined, refused: refused() || undefined });
      if (res.touchId) {
        save(recorded(res.touchId, res.events, before));
        if (res.events) saveTold([...told(), res.touchId]);
      } else if (before.pending) save({ ...before, pending: undefined });
      return res;
    } catch {
      save({ ...before, at: before.id ? before.at : nowMs(), pending: from });
      return null;
    }
  }

  function open(from: AdOpen): Promise<AdOpened | null> {
    const mine = request(from).then((res) => {
      if (opening === mine) opening = null;
      // Товар, на который привела реклама, открылся раньше, чем записался переход.
      if (res) viewed();
      return res;
    });
    opening = mine;
    return mine;
  }

  /** Ответы уходят по одному, и каждый шаг берёт последний: «да» и «нет» подряд не обгоняют друг друга. */
  function inTurn(step: () => Promise<void>): void {
    answers = answers.then(step).catch(() => undefined);
  }
  const answer = () => inTurn(tell);

  async function tell(): Promise<void> {
    const id = await touchId().catch(() => null);
    // До отправки: ответ сервера может потеряться, а согласие — уже записаться.
    if (id) saveTold([...told(), id]);
    if (adConsentCell.read() !== "1") return refuse();
    // Сначала ответ, потом просмотр: до него сервер события отбрасывает.
    if (await send({ consent: true })) viewed();
  }

  /** Что не дошло, остаётся в списке до следующего открытия магазина. */
  async function refuse(): Promise<void> {
    for (const id of told()) {
      if (adConsentCell.read() !== "0") return;
      try {
        await api.update(id, { consent: false });
        // Пока ждали, в другой вкладке могли разрешить: тогда переход остаётся в списке.
        if (adConsentCell.read() === "0") saveTold(told().filter((x) => x !== id));
      } catch {
        // Нет связи: повторит resume().
      }
    }
  }

  return {
    open,
    login: (loginId) => void send({ loginId }),
    claim() {
      const v = visit();
      if (!opening && (!v || v.claimed)) return;
      void send({}).then((ok) => {
        const now = visit();
        if (ok && now) save({ ...now, claimed: true });
      });
    },
    checkout: () => void send({ checkout: true }),
    view(productId) {
      product = productId;
      // Пока переход не записан, просмотр отправит open().
      if (opening || visit()?.pending) void touchId();
      else viewed();
    },
    cart(productId) {
      void touchId().then(() => {
        if (allowed()) void send({ event: "CART", productId });
      });
    },
    consent(yes) {
      adConsentCell.write(yes ? "1" : "0");
      // Ответ относится к переходу, который открыт сейчас, даже если следом начнётся новый.
      const id = visit()?.id;
      if (id) saveTold([...told(), id]);
      answer();
    },
    resume() {
      if (adVisitCell.read() !== null && !visit()) adVisitCell.write(null);
      if (refused()) inTurn(refuse);
    },
  };
}
