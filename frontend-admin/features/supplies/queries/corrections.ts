"use client";

/** Исправление принятого: расчёт «было → станет» и сама правка. */
import { ApiError, hasErrorCode } from "@shop/core/errors";
import { QUERY_PRESETS } from "@shop/core/query";
import { nowMs } from "@shop/core/time";
import { toast } from "@shop/ui/toast";
import { useQuery } from "@tanstack/react-query";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import { isReassigning, type Correcting, type Reassigning } from "../model/correction";
import { refreshIn } from "../model/receipt";
import type { SupplyPriceChoice } from "../model/types";
import { explain, useDesk } from "./desk";

/** Ничего не меняет. `paused` — правка уже отправлена. */
export function useCorrectionPreview(asked: Correcting, paused: boolean) {
  const { view, settling } = useDesk();
  return useQuery({
    queryKey: supplyKeys.correction(view.id, asked),
    queryFn: () => (isReassigning(asked) ? suppliesApi.previewReassign(view.id, asked.lineId, asked.targetId) : suppliesApi.previewCorrection(view.id, asked)),
    enabled: !paused && !settling,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expires ?? null, nowMs()),
  });
}

const MOVED = ["PREVIEW_CHANGED", "PRICE_BASIS_CHANGED", "PRICE_CONFIRMATION_REQUIRED"] as const;

export function useCorrect() {
  const desk = useDesk();
  const id = desk.view.id;

  const reassign = async (asked: Reassigning, reason: string, token: string) => {
    // В списке версии нет: берём её перед самой командой, а подпись расчёта не даст перенести в изменившуюся поставку.
    const { version } = await suppliesApi.one(asked.targetId);
    const body = { lineId: Number(asked.lineId), targetId: Number(asked.targetId), targetVersion: version, token, reason };
    await desk.run("reassign", { asked, reason }, (head) => suppliesApi.reassign(id, body, head));
  };

  return {
    busy: desk.lane.acting !== null,
    /** Подпись расчёта в отпечаток команды не входит: повтор после обрыва должен остаться той же командой. */
    apply: async (asked: Correcting, reason: string, price: SupplyPriceChoice | null, token: string): Promise<boolean> => {
      try {
        if (isReassigning(asked)) await reassign(asked, reason, token);
        else {
          const correction = { ...asked, reason, price: price ? { ...price, priceMinor: price.priceMinor ?? undefined } : undefined };
          await desk.run("correct", correction, (head) => suppliesApi.correct(id, { correction, token }, head), true);
        }
        return true;
      } catch (e) {
        const moved = e instanceof ApiError && MOVED.some((code) => hasErrorCode(e, code));
        toast.error(moved ? "Пока вы смотрели, данные изменились. Проверьте расчёт ещё раз" : explain(e));
        return false;
      }
    },
  };
}
