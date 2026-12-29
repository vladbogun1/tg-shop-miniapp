"use client";

/** Разбор отложенного и отмена уже сделанного в коробке. */
import { hasErrorCode } from "@shop/core/errors";
import { QUERY_PRESETS } from "@shop/core/query";
import { nowMs } from "@shop/core/time";
import { toast } from "@shop/ui/toast";
import { useQuery } from "@tanstack/react-query";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import type { SupplyResolution } from "../model/issue";
import { refreshIn } from "../model/receipt";
import type { SupplyMutation, SupplyPriceChoice } from "../model/types";
import { explain, useDesk } from "./desk";

/** Что сделает решение; ничего не меняет. `paused` — оно уже отправлено, спрашивать больше не о чем. Лежит под ключом поставки и перечитывается вместе с ней. */
export function useResolutionPreview(resolution: SupplyResolution, paused: boolean) {
  const { view, settling } = useDesk();
  return useQuery({
    queryKey: supplyKeys.resolution(view.id, resolution),
    queryFn: () => suppliesApi.previewResolution(view.id, resolution),
    enabled: !paused && !settling,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expiresAt ?? null, nowMs()),
  });
}

export function useResolve() {
  const desk = useDesk();
  return async (resolution: SupplyResolution, price: SupplyPriceChoice | null, token: string | null): Promise<boolean> => {
    const body = { resolution, price, token };
    try {
      // Подпись расчёта в отпечаток команды не входит: повтор после обрыва должен остаться той же командой.
      await desk.run("resolve", { resolution, price }, (head) => suppliesApi.resolveIssue(desk.view.id, body, head), true);
      return true;
    } catch (e) {
      const moved = hasErrorCode(e, "PREVIEW_CHANGED") || hasErrorCode(e, "PRICE_BASIS_CHANGED");
      toast.error(moved ? "Пока вы смотрели, данные изменились. Проверьте расчёт ещё раз" : explain(e));
      return false;
    }
  };
}

const priceStays = (done: SupplyMutation) => {
  if (done.warnings.includes("PRICE_STAYS")) toast.info("Цена в магазине осталась новой: после прихода её уже меняли");
};

export function useTakingBack() {
  const desk = useDesk();
  const id = desk.view.id;
  return {
    busy: desk.lane.acting !== null,
    box: async (box: string, reason: string): Promise<boolean> => {
      const done = await desk.act("reverse", { box }, (head) => suppliesApi.reverseBox(id, box, reason, head));
      if (done) priceStays(done);
      return done !== null;
    },
    decision: async (box: string, decision: number, reason: string): Promise<boolean> => {
      const body = { box: Number(box), decision, reason };
      const done = await desk.act("undo-resolve", body, (head) => suppliesApi.undoIssue(id, body, head));
      if (done) priceStays(done);
      return done !== null;
    },
  };
}
