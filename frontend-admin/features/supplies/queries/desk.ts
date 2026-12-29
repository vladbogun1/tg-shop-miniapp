"use client";

/**
 * «Рабочее место» одной поставки: прочитанная поставка, полоса её команд и единый способ что-то сделать. Экран и его
 * шторки берут всё отсюда, чтобы ключи, версии и ошибки не разъезжались по компонентам.
 */
import { ApiError, errorMessage, hasErrorCode } from "@shop/core/errors";
import { holdReload } from "@shop/core/chunk-recovery";
import { toast } from "@shop/ui/toast";
import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import { useUnsavedGuard } from "@/lib/use-unsaved-guard";
import type { EditField, EditHead } from "../model/edit-queue";
import { PendingEditsError, saveState, valueIn, type LaneState, type SaveState, type Source } from "../model/lane";
import { pairsOf, type Pair } from "../model/ledger";
import type { SupplyMutation, SupplyView } from "../model/types";
import { useLane } from "../lanes";

/** `null` — не получилось, человеку уже сказано почему. */
export type Act = (
  name: string,
  body: unknown,
  send: (head: EditHead) => Promise<SupplyMutation>,
  /** Повторить самому, если поставку успели изменить: только когда смысл действия от этого не меняется. */
  again?: boolean,
) => Promise<SupplyMutation | null>;

type Run = (...args: Parameters<Act>) => Promise<SupplyMutation>;

export interface Desk {
  view: SupplyView;
  pairs: Pair[];
  lane: LaneState;
  save: SaveState;
  /** Действие ушло, но поставка с его итогом ещё не прочитана. */
  settling: boolean;
  act: Act;
  /** То же действие, но об отказе скажет тот, кто его начал. */
  run: Run;
  value(field: EditField, target: string, server: string | undefined): string;
  edit(field: EditField, target: string, value: string, server: string | undefined): void;
  settle(editId: number, mine: boolean): void;
  /** Прочитана ведомость коробки этой версии. */
  saw(version: number, source: Source): void;
  /** Дождаться сохранения введённого; не сохранилось — ошибка со словами для человека. */
  flush(): Promise<void>;
  retry(): void;
  /** Черновик, который этот админ может менять. */
  editable: boolean;
}

const DeskContext = createContext<Desk | null>(null);
export const DeskProvider = DeskContext.Provider;

export function useDesk(): Desk {
  const desk = useContext(DeskContext);
  if (!desk) throw new Error("Экран поставки без DeskProvider");
  return desk;
}

/** Имени нет, когда поставку изменил не человек: дочитались скрины, заполнились карточки. */
function conflictText(e: unknown): string {
  const by = e instanceof ApiError ? String(e.details.changedBy ?? "") : "";
  return `${by ? `Поставку только что изменили: ${by}` : "Поставка только что обновилась"}. Посмотрите, что поменялось, и повторите`;
}

export function explain(e: unknown): string {
  if (e instanceof PendingEditsError) return e.message;
  if (hasErrorCode(e, "VERSION_CONFLICT")) return conflictText(e);
  return errorMessage(e, undefined, "Не получилось. Проверьте связь и повторите");
}

export function useDeskOf(id: string, view: SupplyView | undefined): Desk | null {
  const { lane, state } = useLane(id);
  const [reached, setReached] = useState(0);
  const save = saveState(state);

  const version = view?.version;
  useEffect(() => {
    if (version !== undefined) lane.saw(version);
  }, [lane, version]);

  // Пока правка не дошла, страница не перезагружается сама, а закрытие вкладки переспрашивает.
  const unsaved = save !== "saved" || state.acting !== null;
  useUnsavedGuard(unsaved);
  useEffect(() => (unsaved ? holdReload() : undefined), [unsaved]);

  const run = useCallback<Run>(
    async (name, body, send, again) => {
      const result = await lane.run(name, body, send, again);
      setReached((r) => Math.max(r, result.version));
      return result;
    },
    [lane],
  );
  const act = useCallback<Act>(
    async (...command) => {
      try {
        return await run(...command);
      } catch (e) {
        toast.error(explain(e));
        return null;
      }
    },
    [run],
  );

  const pairs = useMemo(() => (view ? pairsOf(view) : []), [view]);
  return useMemo(
    () =>
      view
        ? {
            view,
            pairs,
            lane: state,
            save,
            settling: view.version < reached,
            act,
            run,
            value: (field, target, server) => valueIn(state, field, target, server ?? ""),
            edit: (field, target, value, server) => lane.edit(field, target, value, server ?? ""),
            settle: (editId, mine) => lane.settle(editId, mine),
            saw: (seen, source) => lane.saw(seen, source),
            flush: () => lane.flush(),
            retry: lane.kick,
            editable: view.mayEdit && !view.deleted && (view.phase === "REVIEW" || view.phase === "READING"),
          }
        : null,
    [view, pairs, state, save, reached, act, run, lane],
  );
}
