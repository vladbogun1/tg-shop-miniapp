/**
 * Полоса команд одной поставки: всё, что её меняет, идёт по одному и от последней известной версии. Правки полей
 * уходят сами, разовые действия (ответ, фиксация, приёмка) ждут, пока правки сохранятся, и не идут, если какая-то
 * из них застряла: человек должен увидеть то же, что посчитает сервер.
 *
 * Без React и без адресов API: чем отправлять и где хранить — передают снаружи (`lanes.ts`).
 */
import { ApiError, errorMessage, hasErrorCode } from "@shop/core/errors";
import {
  conflicted,
  done,
  enqueue,
  lost,
  next,
  outdated,
  refused,
  resolve,
  shown,
  storable,
  stuck,
  type EditHead,
  type EditQueue,
  type PendingEdit,
} from "./edit-queue";
import type { SupplyField, SupplyMutation } from "./types";

export interface LaneDeps {
  sendEdit(edit: PendingEdit, head: EditHead): Promise<SupplyMutation>;
  newKey(): string;
  /** Поставка изменилась: перечитать. */
  changed(): void;
  load(): PendingEdit[];
  save(queue: PendingEdit[]): void;
  later(ms: number, run: () => void): void;
}

/** Сохранено, но в прочитанной поставке этого ещё нет: пока она не дошла, показываем сохранённое. */
interface Settled {
  field: SupplyField;
  target: string;
  value: string;
  version: number;
}

export interface LaneState {
  queue: EditQueue;
  settled: readonly Settled[];
  /** Последняя отправка не дошла: правки ждут связи. */
  offline: boolean;
  /** Идёт разовое действие. */
  acting: string | null;
}

/** Действие не началось: сначала разобраться с правками. */
export class PendingEditsError extends Error {
  constructor(readonly offline: boolean) {
    super(offline ? "Нет связи: правки ещё не сохранены. Повторите, когда она появится." : "Сначала разберитесь с правками, которые не сохранились.");
    this.name = "PendingEditsError";
  }
}

const RETRY_MS = [2_000, 5_000, 15_000, 30_000];

/** Ответа по существу не было: команда могла и пройти, поэтому повторяется с тем же ключом. */
export function noAnswer(e: unknown): boolean {
  if (!(e instanceof ApiError)) return true;
  return e.status === 0 || e.status === 401 || e.status === 408 || e.status === 429 || e.status >= 500 || hasErrorCode(e, "BUSY");
}

export class SupplyLane {
  private state: LaneState;
  private version = 0;
  private busy: Promise<unknown> = Promise.resolve();
  private readonly listeners = new Set<() => void>();
  /** Действия, на которые не пришёл ответ: повтор той же кнопкой уйдёт с тем же ключом. */
  private readonly unanswered = new Map<string, EditHead>();
  private failures = 0;
  private waiting = false;

  constructor(private readonly deps: LaneDeps) {
    this.state = { queue: deps.load(), settled: [], offline: false, acting: null };
  }

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  snapshot = (): LaneState => this.state;

  /** Пришла поставка с сервера. */
  saw(version: number): void {
    this.version = Math.max(this.version, version);
    if (this.state.settled.some((s) => s.version <= version)) {
      this.set({ settled: this.state.settled.filter((s) => s.version > version) });
    }
    if (this.state.queue.some((e) => e.state === "queued") && !this.waiting) this.kick();
  }

  value(field: SupplyField, target: string, server: string): string {
    return valueIn(this.state, field, target, server);
  }

  edit(field: SupplyField, target: string, value: string, server: string): void {
    this.put(enqueue(this.state.queue, { field, target, before: this.value(field, target, server), after: value }));
    this.kick();
  }

  settle(id: number, mine: boolean): void {
    this.put(resolve(this.state.queue, id, mine));
    this.kick();
  }

  /** Отправить то, что ждёт; ещё и по кнопке «Повторить» и при появлении связи. */
  kick = (): void => {
    void this.alone(() => this.pump());
  };

  /**
   * Разовое действие. `again` — повторить один раз, если поставку успели изменить: только для действий, смысл которых
   * от этого не меняется.
   */
  run<T extends { version: number }>(name: string, body: unknown, send: (head: EditHead) => Promise<T>, again = false): Promise<T> {
    return this.alone(async () => {
      await this.pump();
      if (this.state.queue.length > 0) throw new PendingEditsError(this.state.offline);
      this.set({ acting: name });
      try {
        return await this.act(`${name}|${JSON.stringify(body ?? null)}`, send, again);
      } finally {
        this.set({ acting: null });
      }
    });
  }

  private async act<T extends { version: number }>(sign: string, send: (head: EditHead) => Promise<T>, again: boolean): Promise<T> {
    const head = this.unanswered.get(sign) ?? this.head();
    this.unanswered.delete(sign);
    try {
      const result = await send(head);
      this.version = Math.max(this.version, result.version);
      this.deps.changed();
      return result;
    } catch (e) {
      if (noAnswer(e)) {
        this.unanswered.set(sign, head);
        throw e;
      }
      this.deps.changed();
      if (this.stale(e) && again) return this.act(sign, send, false);
      throw e;
    }
  }

  private async pump(): Promise<void> {
    // Версия ещё не известна (правки подняты из хранилища) — дождаться поставки.
    while (this.version > 0) {
      const step = next(this.state.queue, () => this.head());
      if (!step) return;
      this.put(step.queue);
      if (!(await this.send(step.edit))) return;
    }
  }

  /** @return false — связи нет, дальше не идём */
  private async send(edit: PendingEdit & { head: EditHead }): Promise<boolean> {
    try {
      const result = await this.deps.sendEdit(edit, edit.head);
      this.version = Math.max(this.version, result.version);
      const settled = this.state.settled.filter((s) => s.field !== edit.field || s.target !== edit.target);
      this.set({ settled: [...settled, { field: edit.field, target: edit.target, value: edit.after, version: result.version }] });
      this.put(done(this.state.queue, edit.id));
      this.connected();
      this.deps.changed();
      return true;
    } catch (e) {
      if (noAnswer(e)) {
        this.put(lost(this.state.queue, edit.id));
        this.retry();
        return false;
      }
      this.connected();
      this.put(this.answered(e, edit));
      this.deps.changed();
      return true;
    }
  }

  private answered(e: unknown, edit: PendingEdit): EditQueue {
    if (this.stale(e)) return outdated(this.state.queue, edit.id);
    if (e instanceof ApiError && hasErrorCode(e, "VALUE_CHANGED")) {
      const current = String(e.details.current ?? "");
      // Там уже то, что мы и хотели: ту же правку успела отправить вторая вкладка.
      return current === edit.after ? done(this.state.queue, edit.id) : conflicted(this.state.queue, edit.id, current);
    }
    return refused(this.state.queue, edit.id, errorMessage(e, undefined, "Не сохранилось. Попробуйте ещё раз."));
  }

  private stale(e: unknown): boolean {
    if (!(e instanceof ApiError) || !hasErrorCode(e, "VERSION_CONFLICT")) return false;
    const current = Number(e.details.currentVersion);
    if (Number.isFinite(current)) this.version = Math.max(this.version, current);
    return true;
  }

  private connected(): void {
    this.failures = 0;
    if (this.state.offline) this.set({ offline: false });
  }

  private retry(): void {
    this.set({ offline: true });
    if (this.waiting) return;
    this.waiting = true;
    const pause = RETRY_MS[Math.min(this.failures++, RETRY_MS.length - 1)];
    this.deps.later(pause, () => {
      this.waiting = false;
      this.kick();
    });
  }

  private head(): EditHead {
    return { key: this.deps.newKey(), version: this.version };
  }

  private alone<T>(work: () => Promise<T>): Promise<T> {
    const result = this.busy.then(work);
    this.busy = result.catch(() => undefined);
    return result;
  }

  private put(queue: EditQueue): void {
    if (queue === this.state.queue) return;
    this.set({ queue });
    this.deps.save(storable(queue));
  }

  private set(change: Partial<LaneState>): void {
    this.state = { ...this.state, ...change };
    for (const l of this.listeners) l();
  }
}

/** Что показать в поле: правка в пути, только что сохранённое или ответ сервера. */
export function valueIn(state: LaneState, field: SupplyField, target: string, server: string): string {
  const saved = state.settled.find((s) => s.field === field && s.target === target);
  return shown(state.queue, field, target, saved ? saved.value : server);
}

export type SaveState = "saved" | "saving" | "offline" | "stuck";

export function saveState(state: LaneState): SaveState {
  if (stuck(state.queue).length > 0) return "stuck";
  if (state.queue.length === 0) return "saved";
  return state.offline ? "offline" : "saving";
}
