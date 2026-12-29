"use client";

/** Приёмка коробки: её этапы в адресе, ведомость, расчёт прихода и само зачисление. */
import { hasErrorCode } from "@shop/core/errors";
import { QUERY_PRESETS } from "@shop/core/query";
import { nowMs } from "@shop/core/time";
import { toast } from "@shop/ui/toast";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import { noAnswer, PendingEditsError } from "../model/lane";
import { refreshIn, type ReceivePlan } from "../model/receipt";
import { explain, useDesk } from "./desk";
import { useUrlChoice } from "./use-url-param";

const STAGES = ["order", "count", "receipt"] as const;
export type Stage = (typeof STAGES)[number];

/** Заказ, слепой пересчёт или расчёт прихода: перезагрузка возвращает туда же. */
export const useStage = () => useUrlChoice<Stage>("stage", STAGES);

export function useSheet(box: string) {
  const { view, saw } = useDesk();
  const sheet = useQuery({ queryKey: supplyKeys.sheet(view.id, box), queryFn: () => suppliesApi.sheet(view.id, box), retry: false, ...QUERY_PRESETS.live });
  const version = sheet.data?.version;
  // Полоса держит только что сохранённые числа, пока их не принесёт сама ведомость.
  const tell = useRef(saw);
  useEffect(() => {
    tell.current = saw;
  }, [saw]);
  useEffect(() => {
    if (version !== undefined) tell.current(version, "sheet");
  }, [version]);
  return sheet;
}

/** @param paused приход уже отправлен: новый расчёт только мешал бы */
export function useReceipt(box: string, paused: boolean) {
  const { view, settling } = useDesk();
  return useQuery({
    queryKey: supplyKeys.receipt(view.id, box, true),
    queryFn: () => suppliesApi.receipt(view.id, box, true),
    enabled: !paused && !settling,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expiresAt ?? null, nowMs()),
  });
}

export function useBoxResult(box: string) {
  const { view } = useDesk();
  return useQuery({ queryKey: supplyKeys.boxResult(view.id, box), queryFn: () => suppliesApi.boxResult(view.id, box), ...QUERY_PRESETS.list });
}

export interface Receiving {
  plan: ReceivePlan;
  state: "sending" | "done" | "failed";
}

/** Сообщения покупателям сервер держит 15 секунд; отменить нужно успеть раньше. */
const UNDO_MS = 13_000;

export interface Undoable {
  box: string;
  no: number;
  until: number;
}

/**
 * Зачисление коробки. Живёт выше экранов этапов: пока идёт сцена, поставка под ней уже меняет этап.
 *
 * Нет ответа — исход неизвестен: повтор уходит с тем же ключом, и дважды коробка не зачислится.
 */
export function useReceiving(onPosted: () => void) {
  const { view, run } = useDesk();
  const cache = useQueryClient();
  const [now, setNow] = useState<Receiving | null>(null);
  const [undo, setUndo] = useState<Undoable | null>(null);

  const posted = (plan: ReceivePlan) => {
    setNow({ plan, state: "done" });
    setUndo({ box: plan.box, no: plan.no, until: nowMs() + UNDO_MS });
    onPosted();
  };

  /** Прочитать поставку и узнать, зачислена ли коробка. */
  const alreadyIn = async (box: string) => {
    await cache.invalidateQueries({ queryKey: supplyKeys.one(view.id), exact: true });
    const fresh = await suppliesApi.one(view.id).catch(() => null);
    return fresh?.boxes.some((b) => b.id === box && b.state === "POSTED") ?? false;
  };

  const receive = async (plan: ReceivePlan) => {
    setNow({ plan, state: "sending" });
    setUndo(null);
    try {
      await run("post", { box: plan.box }, (head) => suppliesApi.post(view.id, plan.box, { token: plan.token, finishedBox: true }, head), false);
      posted(plan);
    } catch (e) {
      if (!(e instanceof PendingEditsError) && noAnswer(e)) return setNow({ plan, state: "failed" });
      const maybeIn = hasErrorCode(e, "BOX_CLOSED") || hasErrorCode(e, "VERSION_CONFLICT");
      const done = maybeIn && (await alreadyIn(plan.box));
      setNow(null);
      if (done) {
        toast.info("Коробка уже зачислена");
        onPosted();
      } else toast.error(explain(e));
    }
  };

  /** Вернуться с экрана «Связь пропала»: что стало с коробкой, покажет поставка. */
  const leave = async () => {
    const plan = now?.plan;
    setNow(null);
    if (plan && (await alreadyIn(plan.box))) {
      toast.info("Коробка зачислена");
      onPosted();
    }
  };

  return { now, undo, receive, leave, close: () => setNow(null), forget: () => setUndo(null) };
}
