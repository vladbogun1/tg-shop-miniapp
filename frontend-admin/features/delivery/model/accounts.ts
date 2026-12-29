/** Кабинеты НП словами, без React: что делает кабинет, что с ним можно, о чём спросить перед действием. */
import type { NpAccount } from "./types";

export function parcelsText(n: number): string {
  const d = n % 10;
  const h = n % 100;
  if (d === 1 && h !== 11) return `${n} посылка`;
  return d >= 2 && d <= 4 && (h < 12 || h > 14) ? `${n} посылки` : `${n} посылок`;
}

export function keyText(a: Pick<NpAccount, "keyState" | "keyTail" | "serverKey">): string {
  if (a.keyState === "MISSING") return "Ключа нет";
  if (a.keyState === "BROKEN") return "Ключ не читается, введите его заново";
  return `Ключ ···· ${a.keyTail ?? ""}${a.serverKey ? " (задан на сервере)" : ""}`;
}

/** Одна строка о том, чем кабинет занят. */
export function accountJob(a: Pick<NpAccount, "creating" | "closed" | "moving" | "notReady">): string {
  const rest = a.moving > 0 ? `в работе ${parcelsText(a.moving)}` : "посылок в работе нет";
  // О том, что он создаёт ТТН, говорит значок рядом с названием.
  if (a.creating) return rest.charAt(0).toUpperCase() + rest.slice(1);
  if (a.closed) return a.moving > 0 ? `Закрыт, доводит до конца старые: ${parcelsText(a.moving)}` : "Закрыт, посылок в работе нет";
  return a.notReady ? `Пока не готов: ${a.notReady}` : `Новых ТТН не создаёт, ${rest}`;
}

/** Почему ключ ещё нужен, когда посылок в работе уже нет; null — вопроса не возникает. */
export function keyNeededText(a: NpAccount): string | null {
  if (a.creating || a.moving > 0 || a.inWork === 0) return null;
  return `Ключ пока не стереть: ${parcelsText(a.inWork)} получены меньше месяца назад, покупатель ещё может вернуть их через НП.`;
}

export type AccountAction = "check" | "load" | "rename" | "key" | "close" | "reopen" | "eraseKey" | "remove";

/** Что можно сделать с кабинетом. Выбор, ключи и закрытие — только главный админ. */
export function accountActions(a: NpAccount, superAdmin: boolean): AccountAction[] {
  const hasKey = a.keyState === "SET";
  const out: AccountAction[] = hasKey ? ["check", "load"] : [];
  if (!superAdmin) return out;
  out.push("rename", "key");
  if (a.creating) return out;
  out.push(a.closed ? "reopen" : "close");
  if (a.inWork === 0 && a.keyState !== "MISSING" && !a.deletable) out.push("eraseKey");
  if (a.deletable) out.push("remove");
  return out;
}

export interface Question {
  title: string;
  lines: string[];
  confirmLabel: string;
  danger?: boolean;
}

export function selectQuestion(a: NpAccount, now: NpAccount | undefined): Question {
  return {
    title: `Новые заказы отправлять через «${a.name}»?`,
    lines: [
      `Заказы, оформленные с этого момента, уйдут через кабинет «${a.name}», и наложка придёт этому отправителю.`,
      ...(now ? [`Уже оформленные заказы и посылки останутся за «${now.name}». Заказы без ТТН можно передать: «Настройки» → «ФОПы».`] : []),
      `Если у «${a.name}» подключена своя касса monobank, оплата новых заказов пойдёт в неё, если нет — туда же, куда сейчас.`,
      `Невыкупленные новые посылки вернутся на имя: ${a.sender?.counterpartyName ?? a.name}.`,
    ],
    confirmLabel: "Переключить",
  };
}

export function stepQuestion(a: NpAccount, step: "close" | "eraseKey" | "remove"): Question {
  if (step === "close") {
    return {
      title: `Закрыть кабинет «${a.name}»?`,
      lines: ["Новых ТТН он создавать не будет.", a.moving > 0 ? `${parcelsText(a.moving)} магазин доведёт до конца: статусы, печать, отмена и возвраты.` : "Посылок в работе нет."],
      confirmLabel: "Закрыть кабинет",
    };
  }
  if (step === "eraseKey") {
    return {
      title: `Стереть ключ кабинета «${a.name}»?`,
      lines: ["Старые ТТН этого кабинета останутся в заказах, но печатать и менять их магазин уже не сможет.", "Чтобы вернуть кабинет, ключ придётся ввести заново."],
      confirmLabel: "Стереть ключ",
      danger: true,
    };
  }
  return { title: `Удалить кабинет «${a.name}»?`, lines: ["Он не создал ни одной ТТН. Ключ удалится вместе с ним."], confirmLabel: "Удалить", danger: true };
}
