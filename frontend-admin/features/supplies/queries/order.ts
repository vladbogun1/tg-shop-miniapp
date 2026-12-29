"use client";

/** Действия с заказом целиком: отмена, перенос, объединение, предзаказ, срок. */
import { hasErrorCode } from "@shop/core/errors";
import { QUERY_PRESETS } from "@shop/core/query";
import { nowMs } from "@shop/core/time";
import { toast } from "@shop/ui/toast";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import type { EditHead } from "../model/edit-queue";
import { refreshIn } from "../model/receipt";
import type { SupplyMutation, SupplyPreorderTerms, SupplyRegrouped, SupplyTransportRequest } from "../model/types";
import { explain, useDesk } from "./desk";

/** Общий текст сервера «после этого поле уже меняли» про заказ целиком ничего не объясняет. */
const DEPENDS = {
  reopen: "Вернуть в сверку нельзя: строки уже делили или переносили, либо покупатели ждут этот товар по предзаказу",
  restore: "Вернуть нельзя: после отмены эти строки уже изменились",
  move: "Перенести нельзя: на эти строки уже разнесён отдельный расход или поставку изменили",
  back: "Вернуть нельзя: закупку этих строк исправили только в одной из поставок, либо их уже разделили",
  merge: "Объединить нельзя: одна из поставок заведена в старом разделе",
  unmerge: "Разъединить нельзя: после объединения поставку уже изменили",
  split: "Разделить нельзя: на эту строку разнесён отдельный расход",
  join: "Собрать нельзя: закупку одной из частей исправили",
} as const;

const WARNING: Record<string, string> = {
  EXPENSES_STAY: "Расходы остались в прежней поставке",
  PREORDER_OFF: "Там, где теперь товар, предзаказ выключен. Включите его, если он нужен",
};

/** Что будет с очередью и деньгами, если товар не ждать. `paused` — отмена уже отправлена. */
export function useCancelPreview(lineIds: readonly string[], paused: boolean) {
  const { view, settling } = useDesk();
  return useQuery({
    queryKey: supplyKeys.cancelPreview(view.id, lineIds),
    queryFn: () => suppliesApi.previewCancel(view.id, lineIds),
    enabled: !paused && !settling,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expires ?? null, nowMs()),
  });
}

export function usePreorderPreview(terms: SupplyPreorderTerms, paused: boolean) {
  const { view, settling } = useDesk();
  return useQuery({
    queryKey: supplyKeys.preorderPreview(view.id, terms),
    queryFn: () => suppliesApi.previewPreorder(view.id, terms),
    enabled: !paused && !settling,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expires ?? null, nowMs()),
  });
}

/** Кто ждёт товары этой поставки. */
export function useSupplyQueue() {
  const { view } = useDesk();
  return useQuery({ queryKey: supplyKeys.queue(view.id), queryFn: () => suppliesApi.queue(view.id), ...QUERY_PRESETS.live });
}

export interface Cancelling {
  lineIds: string[];
  queue: "KEEP" | "CLOSE" | null;
  lost: boolean;
  reason: string;
}

export function useOrderActions() {
  const desk = useDesk();
  const client = useQueryClient();
  const id = desk.view.id;

  const attempt = async (depends: keyof typeof DEPENDS | null, work: () => Promise<SupplyMutation>): Promise<boolean> => {
    try {
      const done = await work();
      for (const w of done.warnings) if (WARNING[w]) toast.info(WARNING[w]);
      return true;
    } catch (e) {
      const moved = hasErrorCode(e, "PREVIEW_CHANGED");
      toast.error(moved ? "Пока вы смотрели, данные изменились. Проверьте ещё раз" : depends && hasErrorCode(e, "HAS_DEPENDENCIES") ? DEPENDS[depends] : explain(e));
      return false;
    }
  };

  /** Команда меняет две поставки: версию второй берём перед самой командой, а потом перечитываем и её. */
  const together = async (name: string, other: string | null, body: unknown, send: (version: number | null, head: EditHead) => Promise<SupplyRegrouped>) => {
    const version = other === null ? null : (await suppliesApi.one(other)).version;
    let touched: string[] = [];
    const done = await desk.run(name, { other, body }, async (head) => {
      const both = await send(version, head);
      touched = both.others.map((o) => o.id);
      return both.supply;
    });
    for (const t of touched) {
      void client.invalidateQueries({ queryKey: supplyKeys.one(t) });
      void client.invalidateQueries({ queryKey: supplyKeys.history(t) });
    }
    return { done, other: touched[0] ?? null };
  };

  return {
    busy: desk.lane.acting !== null,
    reopen: (reason: string) => attempt("reopen", () => desk.run("reopen", { reason }, (head) => suppliesApi.reopen(id, reason, head))),
    /** Подпись расчёта в отпечаток команды не входит: повтор после обрыва должен остаться той же командой. */
    cancel: (body: Cancelling, token: string) => attempt(null, () => desk.run("cancel", body, (head) => suppliesApi.cancel(id, { ...body, token }, head), true)),
    /** @param closing что именно перестали ждать; null — вернуть всю отменённую поставку */
    restore: (closing: number | null) => attempt("restore", () => desk.run("cancel-undo", { closing }, (head) => suppliesApi.undoCancel(id, closing, head))),
    /** @returns номер поставки, где теперь строки; null — не получилось */
    move: async (target: string | null, lineIds: string[]): Promise<string | null> => {
      let there: string | null = null;
      await attempt("move", async () => {
        const { done, other } = await together("transfer", target, lineIds, (version, head) => suppliesApi.transfer(id, { targetId: target, targetVersion: version, lineIds }, head));
        there = other;
        return done;
      });
      return there;
    },
    takeBack: (source: string, lineIds: string[]) =>
      attempt("back", async () => (await together("transfer-undo", source, lineIds, (version, head) => suppliesApi.undoTransfer(id, { sourceId: source, sourceVersion: version ?? 0, lineIds }, head))).done),
    merge: (other: string) => attempt("merge", async () => (await together("merge", other, null, (version, head) => suppliesApi.merge(id, { [other]: version ?? 0 }, head))).done),
    unmerge: (merged: string) =>
      attempt("unmerge", async () => (await together("merge-undo", merged, null, (version, head) => suppliesApi.undoMerge(id, merged, version ?? 0, head))).done),
    split: (lineId: string, parts: number[]) => attempt("split", () => desk.run("split", { lineId, parts }, (head) => suppliesApi.split(id, lineId, parts, head))),
    join: (lineId: string) => attempt("join", () => desk.run("join", { lineId }, (head) => suppliesApi.join(id, lineId, head))),
    preorder: (terms: SupplyPreorderTerms, token: string) => attempt(null, () => desk.run("preorder", terms, (head) => suppliesApi.preorder(id, terms, token, head), true)),
    removeFromQueue: (place: number, reason: string) => attempt(null, () => desk.run("queue-remove", { place, reason }, (head) => suppliesApi.removeFromQueue(id, place, reason, head), true)),
    transport: (body: SupplyTransportRequest) => attempt(null, () => desk.run("transport", body, (head) => suppliesApi.transport(id, body, head), true)),
  };
}
