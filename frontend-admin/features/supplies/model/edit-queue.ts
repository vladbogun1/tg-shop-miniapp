/**
 * Очередь правок полей поставки — чистые функции, без сети и React.
 *
 * Правило сервера: ключ команды привязан к её версии и телу. Поэтому отправленная правка заморожена: после обрыва
 * связи уходит точно такой же (тот же ключ, та же версия), а после «поставку уже изменили» — с новым ключом и новой
 * версией. Чужую правку того же поля мы не затираем: сервер сравнивает `before` с тем, что у него сейчас.
 */
import type { SupplyField } from "./types";

/** COUNT — строка пересчёта коробки: `target` — «коробка|товар», значение — вся строка сразу (`count.ts`). */
export type EditField = SupplyField | "COUNT";

export type EditState = "queued" | "sending" | "conflict" | "failed";

/** С чем правка ушла на сервер: пока ответа нет, менять это нельзя. */
export interface EditHead {
  key: string;
  version: number;
}

export interface PendingEdit {
  id: number;
  field: EditField;
  /** Документ, строка, карточка или валюта; пусто — сама поставка. */
  target: string;
  /** Значения в том виде, в котором их хранит сервер: иначе следующее сравнение не сойдётся. */
  before: string;
  after: string;
  state: EditState;
  head: EditHead | null;
  /** Сколько раз подряд версия оказалась старой. */
  stale: number;
  /** Для conflict — что стоит на сервере сейчас. */
  current: string | null;
  message: string | null;
}

export type EditQueue = readonly PendingEdit[];

/** Больше раз подряд за чужими правками не гонимся: показываем человеку. */
const STALE_LIMIT = 4;

const same = (a: { field: EditField; target: string }, b: { field: EditField; target: string }) =>
  a.field === b.field && a.target === b.target;

const patch = (queue: EditQueue, id: number, change: Partial<PendingEdit>): EditQueue =>
  queue.map((e) => (e.id === id ? { ...e, ...change } : e));

/** Ещё не уходившая правка: её можно переписать. */
const loose = (e: PendingEdit) => e.state === "queued" && e.head === null;

export function enqueue(
  queue: EditQueue,
  edit: { field: EditField; target: string; before: string; after: string },
): EditQueue {
  const waiting = queue.find((e) => same(e, edit) && !(e.state === "sending" || (e.state === "queued" && e.head)));
  // Отказанную или спорную правку новая заменяет: «было» у неё то, что на самом деле стоит на сервере.
  const before = waiting ? (waiting.current ?? waiting.before) : edit.before;
  const rest = waiting ? queue.filter((e) => e !== waiting) : queue;
  if (before === edit.after) return rest;
  const id = queue.reduce((max, e) => Math.max(max, e.id), 0) + 1;
  const next: PendingEdit = { ...edit, before, id, state: "queued", head: null, stale: 0, current: null, message: null };
  if (!waiting || !loose(waiting)) return [...rest, next];
  // Правка того же поля, ещё не отправленная, остаётся на своём месте в очереди.
  return queue.map((e) => (e === waiting ? { ...next, id: e.id } : e));
}

/** Следующая к отправке; `null` — ждать ответа или нечего. Одна команда за раз. */
export function next(queue: EditQueue, fresh: () => EditHead): { queue: EditQueue; edit: PendingEdit & { head: EditHead } } | null {
  if (queue.some((e) => e.state === "sending")) return null;
  const found = queue.find((e) => e.state === "queued");
  if (!found) return null;
  const edit = { ...found, state: "sending" as const, head: found.head ?? fresh() };
  return { queue: patch(queue, found.id, edit), edit };
}

export function done(queue: EditQueue, id: number): EditQueue {
  return queue.filter((e) => e.id !== id);
}

/** Ответа не было: дошла ли правка — не известно, повтор уйдёт таким же. */
export function lost(queue: EditQueue, id: number): EditQueue {
  return patch(queue, id, { state: "queued" });
}

/** Поставку изменили раньше нас: та же правка, но от новой версии. */
export function outdated(queue: EditQueue, id: number): EditQueue {
  const edit = queue.find((e) => e.id === id);
  if (!edit) return queue;
  if (edit.stale + 1 >= STALE_LIMIT) {
    return refused(queue, id, "Поставку сейчас меняет кто-то ещё. Повторите чуть позже.");
  }
  return patch(queue, id, { state: "queued", head: null, stale: edit.stale + 1 });
}

/** Правка того же поля, поставленная, пока эта была в пути, забирает её место: человек уже решил иначе. */
function settled(queue: EditQueue, id: number, change: Partial<PendingEdit>, base: string): EditQueue {
  const edit = queue.find((e) => e.id === id);
  if (!edit) return queue;
  const later = queue.find((e) => e.id !== id && same(e, edit));
  if (!later) return patch(queue, id, { ...change, head: null });
  const kept = later.after === base ? [] : [later.id];
  return queue
    .filter((e) => e.id !== id && (e.id !== later.id || kept.length > 0))
    .map((e) => (e.id === later.id ? { ...e, ...change, before: base, head: null } : e));
}

/** На сервере в этом поле уже другое значение. */
export function conflicted(queue: EditQueue, id: number, current: string): EditQueue {
  return settled(queue, id, { state: "conflict", current }, current);
}

/** Сервер отказал: значение не подходит, поле закрыто. Более поздняя правка этого поля попробует сама. */
export function refused(queue: EditQueue, id: number, message: string): EditQueue {
  const edit = queue.find((e) => e.id === id);
  if (!edit) return queue;
  const later = queue.some((e) => e.id !== id && same(e, edit));
  return settled(queue, id, later ? {} : { state: "failed", message }, edit.before);
}

/** «Оставить моё» — отправить поверх того, что стоит сейчас; «Взять то, что сейчас» — забыть свою правку. */
export function resolve(queue: EditQueue, id: number, mine: boolean): EditQueue {
  const edit = queue.find((e) => e.id === id);
  if (!edit) return queue;
  if (!mine) return done(queue, id);
  return patch(queue, id, { state: "queued", before: edit.current ?? edit.before, current: null, message: null, head: null, stale: 0 });
}

/** Что показать в поле: последняя правка человека или то, что пришло с сервера. */
export function shown(queue: EditQueue, field: EditField, target: string, server: string): string {
  for (let i = queue.length - 1; i >= 0; i--) {
    const e = queue[i];
    if (e.field === field && e.target === target) return e.after;
  }
  return server;
}

export function editOf(queue: EditQueue, field: EditField, target: string): PendingEdit | null {
  for (let i = queue.length - 1; i >= 0; i--) if (queue[i].field === field && queue[i].target === target) return queue[i];
  return null;
}

/** Правки, которые без человека дальше не пойдут. */
export function stuck(queue: EditQueue): PendingEdit[] {
  return queue.filter((e) => e.state === "conflict" || e.state === "failed");
}

/** Деньги не сохраняются на устройстве: из очереди, пережившей закрытие вкладки, они выпадают. */
const NOT_STORED: readonly EditField[] = ["UNIT", "TOTAL", "RATE", "CARD_PRICE"];

export function storable(queue: EditQueue): PendingEdit[] {
  return queue.filter((e) => !NOT_STORED.includes(e.field)).map((e) => (e.state === "sending" ? { ...e, state: "queued" } : e));
}
