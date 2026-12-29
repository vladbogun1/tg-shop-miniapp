"use client";

/** Итог поставки: деньги, продажи, показ на сайте и история. Всё лежит под ключом поставки и перечитывается с ней. */
import { ApiError, hasErrorCode } from "@shop/core/errors";
import { POLL_INTERVAL, QUERY_PRESETS } from "@shop/core/query";
import { nowMs } from "@shop/core/time";
import { toast } from "@shop/ui/toast";
import { keepPreviousData, useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import { refreshIn } from "../model/receipt";
import { placed } from "../model/shipment";
import type { ShelfAction, SupplyCostCommand, SupplyCostExpense, SupplyCostFile, SupplyPosition, SupplyShelfRequest, SupplySoldLine } from "../model/types";
import { explain, useDesk } from "./desk";

const MOVED = "Пока вы смотрели, данные изменились. Проверьте расчёт ещё раз";

export function useCosts() {
  const { view } = useDesk();
  return useQuery({ queryKey: supplyKeys.costs(view.id), queryFn: () => suppliesApi.costs(view.id), enabled: view.finance, ...QUERY_PRESETS.live });
}

export function useSales() {
  const { view } = useDesk();
  return useQuery({ queryKey: supplyKeys.sales(view.id), queryFn: () => suppliesApi.sales(view.id), enabled: view.finance, ...QUERY_PRESETS.live });
}

/** Сколько после изменения поставки сервер ещё может дописывать созданные карточки: фото, характеристики. */
const FILLING_MS = 60_000;

export function useShelf() {
  const { view } = useDesk();
  return useQuery({
    queryKey: supplyKeys.shelf(view.id),
    queryFn: () => suppliesApi.shelf(view.id),
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => {
      const filling = nowMs() - Date.parse(view.updatedAt) < FILLING_MS && q.state.data?.some((c) => c.missing.length > 0);
      return filling ? POLL_INTERVAL.reading : POLL_INTERVAL.live;
    },
  });
}

export function useSupplyHistory() {
  const { view } = useDesk();
  return useInfiniteQuery({
    queryKey: supplyKeys.history(view.id),
    queryFn: ({ pageParam }) => suppliesApi.history(view.id, pageParam),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
    ...QUERY_PRESETS.live,
  });
}

/** Что изменит расход; ничего не записывает. `paused` — уже отправлено. */
/** Продажи одной строки; строке, по которой ничего не пришло, спрашивать нечего. */
export function useSoldLine(position: Pick<SupplyPosition, "id" | "received" | "replaced">): SupplySoldLine | null {
  const { view } = useDesk();
  const came = position.received + position.replaced > 0;
  const sales = useQuery({ queryKey: supplyKeys.sales(view.id), queryFn: () => suppliesApi.sales(view.id), enabled: view.finance && came && placed(view), ...QUERY_PRESETS.live });
  return (came && sales.data?.lines.find((l) => l.lineId === position.id)) || null;
}

export function useCostPreview(command: SupplyCostCommand | null, paused: boolean) {
  const { view, settling } = useDesk();
  return useQuery({
    queryKey: supplyKeys.costPreview(view.id, command),
    queryFn: () => suppliesApi.previewCosts(view.id, command ?? {}),
    enabled: command !== null && !paused && !settling,
    placeholderData: command === null ? undefined : keepPreviousData,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expires ?? null, nowMs()),
  });
}

export function useCostActions() {
  const desk = useDesk();
  const id = desk.view.id;
  return {
    busy: desk.lane.acting !== null,
    /** Подпись расчёта в отпечаток команды не входит: повтор после обрыва должен остаться той же командой. */
    apply: async (command: SupplyCostCommand, token: string | null): Promise<boolean> => {
      try {
        await desk.run("costs", command, (head) => suppliesApi.applyCosts(id, { command, token }, head), true);
        return true;
      } catch (e) {
        toast.error(hasErrorCode(e, "PREVIEW_CHANGED") ? MOVED : explain(e));
        return false;
      }
    },
    addPaper: async (expense: SupplyCostExpense, file: File): Promise<void> => {
      const what = { expense: expense.id, name: file.name, size: file.size, at: file.lastModified };
      await desk.act("add-paper", what, (head) => suppliesApi.addPaper(id, expense.id, file, head));
    },
    removePaper: async (expense: SupplyCostExpense, file: SupplyCostFile): Promise<void> => {
      await desk.act("remove-paper", { expense: expense.id, file: file.id }, (head) => suppliesApi.removePaper(id, expense.id, file.id, head));
    },
    /** Файл отдаётся только с токеном, поэтому blob; вкладку открываем сразу по нажатию, иначе её заблокирует браузер. */
    openPaper: async (expense: SupplyCostExpense, file: SupplyCostFile): Promise<void> => {
      const tab = window.open("", "_blank");
      try {
        const url = URL.createObjectURL(await suppliesApi.paper(id, expense.id, file.id));
        if (tab) tab.location.href = url;
        else window.location.href = url;
        window.setTimeout(() => URL.revokeObjectURL(url), KEEP_URL_MS);
      } catch (e) {
        tab?.close();
        toast.error(e instanceof ApiError ? e.message : "Документ не открылся");
      }
    },
  };
}

const KEEP_URL_MS = 60_000;

/** Можно ли так поступить с карточкой и скольких покупателей это коснётся. */
export function useShelfPreview(productId: string, action: ShelfAction | null, paused: boolean) {
  const { view, settling } = useDesk();
  return useQuery({
    queryKey: supplyKeys.shelfPreview(view.id, productId, action),
    queryFn: () => suppliesApi.previewShelf(view.id, [productId], action ?? "SHOW"),
    enabled: action !== null && !paused && !settling,
    retry: false,
    ...QUERY_PRESETS.live,
    refetchInterval: (q) => refreshIn(q.state.data?.expires ?? null, nowMs()),
  });
}

export function useShelve() {
  const desk = useDesk();
  return {
    busy: desk.lane.acting !== null,
    apply: async (what: Omit<SupplyShelfRequest, "token">, token: string | null): Promise<boolean> => {
      const body = { ...what, token: token ?? undefined };
      try {
        await desk.run("shelf", what, (head) => suppliesApi.applyShelf(desk.view.id, body, head), true);
        return true;
      } catch (e) {
        toast.error(hasErrorCode(e, "PREVIEW_CHANGED") ? MOVED : explain(e));
        return false;
      }
    },
  };
}
