/**
 * Переход с рекламы в этом браузере: запомнить его и сообщать серверу, что было дальше (вход, оформление,
 * просмотры и корзина). От событий TikTok можно отказаться на странице «Конфиденциальность». Ни одна ошибка отсюда не
 * выходит: реклама не должна мешать покупке. Одинаково у сайта и Mini App, отличается только `api`.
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
/**
 * Отказ ещё не дошёл: «1» — до сервера, «guest» — до аккаунта (отказался гостем, досказать после входа). «Можно» не
 * досылается никогда: пока оно ждало, человек мог отказаться на другом устройстве.
 */
export const adUnsentCell = storageCell(localStore, "mx-ad-unsent");

/** «переход заказ» через запятую: заказы без входа, о которых сервер ещё не узнал. Новый переход их не стирает. */
export const adOrderCell = storageCell(localStore, "mx-ad-order");
const untold = () => adOrderCell.read()?.split(",") ?? [];

function told(): string[] {
  const raw = adToldCell.read();
  return raw ? raw.split(",") : [];
}
const addTold = (id: string) => adToldCell.write([...new Set([...told(), id])].slice(-MAX_TOLD).join(","));

function parseVisit(raw: string | null): AdVisit | null {
  if (!raw) return null;
  try {
    const v = JSON.parse(raw) as AdVisit;
    return typeof v.at === "number" && nowMs() - v.at < LIFETIME_MS ? v : null;
  } catch {
    return null;
  }
}

type AccountAnswer = boolean | "guest" | null;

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
  /** Заказ оформлен без входа: у него нет покупателя, по которому сервер нашёл бы переход сам. */
  ordered(orderId: string): void;
  /** Открытый товар; null — страница закрыта. */
  view(productId: string | null): void;
  cart(productId: string): void;
  consent(granted: boolean): void;
  /** Вошедший мог отказаться на другом устройстве: показать это и здесь. */
  sync(): void;
  /** При каждом открытии магазина: досказать то, что не дошло, и убрать просроченное. */
  resume(): void;
}

export function createAdTracker(api: AdsApi): AdTracker {
  let opening: Promise<AdOpened | null> | null = null;
  let product: string | null = null;
  let answers: Promise<void> = Promise.resolve();
  let asking: Promise<AccountAnswer> | null = null;
  const visit = () => parseVisit(adVisitCell.read());
  const save = (v: AdVisit) => adVisitCell.write(JSON.stringify(v));
  /**
   * Отказ, который ещё надо досказать серверу. Без этой пометки отказ — лишь копия ответа аккаунта: новее может быть
   * другой. «Разрешить» пометку стирает, поэтому она главнее ячейки ответа: та может помнить прежнее значение, если
   * отказались в соседней вкладке.
   */
  const unsent = () => adUnsentCell.read() !== null;
  const refused = () => unsent() || adConsentCell.read() === "0";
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
      const message = await withAnswer(body);
      if (message) await api.update(id, message);
      return true;
    } catch {
      return false;
    }
  }

  /**
   * Сообщение вместе с отказом; null — не сообщать ничего. Копию отказа сервер записал бы как новый отказ, поэтому
   * сначала спрашиваем аккаунт.
   */
  async function withAnswer(body: AdUpdate): Promise<AdUpdate | null> {
    if (!refused()) return body;
    const account = unsent() ? true : await reconcile();
    if (!refused()) return body;
    if (account === true || unsent()) return { ...body, consent: false };
    // Вышел из аккаунта и заказал гостем: заказ в отчёт нужен, а отказ этого браузера действует и для него.
    if (account === "guest" && body.orderId) return { ...body, consent: false };
    // Ответ аккаунта неизвестен: оформление и заказ — события для TikTok, их не отправляем.
    return body.checkout || body.orderId ? null : body;
  }

  /** Без `placed` — досказать заказы, которые не дошли. */
  async function ordered(placed?: string): Promise<void> {
    const touch = placed && (await touchId());
    if (touch) adOrderCell.write([...untold(), `${touch} ${placed}`].join(","));
    for (const entry of untold()) {
      const [id, orderId] = entry.split(" ");
      try {
        const message = await withAnswer({ orderId });
        if (!message) continue;
        await api.update(id, message);
        // Пока ждали, мог добавиться ещё один.
        adOrderCell.write(untold().filter((e) => e !== entry).join(",") || null);
      } catch {
        // Останется в ячейке до следующего открытия.
      }
    }
  }

  const viewed = () => {
    if (product && allowed()) void send({ event: "VIEW", productId: product });
  };

  async function request(from: AdOpen): Promise<AdOpened | null> {
    const before = visit() ?? NONE;
    try {
      const res = await api.open({ ...from, previous: before.id ?? undefined, refused: unsent() || undefined });
      if (res.touchId) {
        save(recorded(res.touchId, res.events, before));
        if (res.events) addTold(res.touchId);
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
    await touchId();
    const said = refused() ? "0" : adConsentCell.read();
    // Ответа нет — говорить нечего: молчание не согласие.
    if (said === null) return;
    const { account } = await api.choose({ refused: said === "0", touchIds: told() });
    // Пока ждали, могли передумать: тогда следующий шаг очереди отправит новый ответ.
    // Сначала ячейка ответа: без пометки отказ держится только на ней.
    if (said === "0" && unsent()) {
      adConsentCell.write("0");
      adUnsentCell.write(account ? null : "guest");
    }
    // До ответа «можно» сервер события отбрасывал.
    if (said === "1") viewed();
  }

  /**
   * Ответ аккаунта новее того, что помнит этот браузер, — кроме отказа, который ещё не дошёл. Возвращает «аккаунт
   * отказался»; "guest" — никто не вошёл; null — спросить не вышло или человек успел ответить сам.
   */
  function reconcile(): Promise<AccountAnswer> {
    if (asking) return asking;
    const asked = answers.then(ask).catch(() => null);
    answers = asked.then(() => undefined);
    asking = asked.finally(() => (asking = null));
    return asking;
  }

  async function ask(): Promise<AccountAnswer> {
    const before = adConsentCell.read();
    const known = await api.choose({});
    if (adUnsentCell.read() || adConsentCell.read() !== before) return null;
    if (!known.account) return "guest";
    if (known.refused) adConsentCell.write("0");
    else if (refused()) {
      adConsentCell.write(null);
      // Пока действовала копия отказа, открытый товар не отправлялся.
      viewed();
    }
    return known.refused;
  }

  return {
    open,
    login: (loginId) => void send({ loginId }),
    claim() {
      if (adUnsentCell.read()) answer();
      else if (refused()) void reconcile();
      const v = visit();
      if (!opening && (!v || v.claimed)) return;
      void send({}).then((ok) => {
        const now = visit();
        if (ok && now) save({ ...now, claimed: true });
      });
    },
    checkout: () => void send({ checkout: true }),
    ordered,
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
      adUnsentCell.write(yes ? null : "1");
      answer();
    },
    resume() {
      if (adVisitCell.read() !== null && !visit()) adVisitCell.write(null);
      if (adUnsentCell.read() === "1") answer();
      void ordered();
    },
    sync: () => void reconcile(),
  };
}
