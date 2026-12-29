"use client";

/**
 * Быстрая правка цены в списке (тело запроса и проверки — model/quick-edit.ts).
 * Оптимистично: новая цена сразу в списке, при любой ошибке сервера список возвращается к снимку до правки.
 * 409 — «цена изменилась: теперь N», чужая цена НЕ перезаписывается.
 * Запись идёт напрямую через `productApi.quick`, а не через `useApiMutation`: тот тихо отбрасывает второе нажатие
 * «в полёте», и правка второго товара пропала бы, пока первый ещё сохраняется.
 */
import { errorMessage, hasErrorCode } from "@shop/core/errors";
import { toast } from "@shop/ui/toast";
import { useQueryClient, type QueryClient, type QueryKey } from "@tanstack/react-query";
import { money } from "@/lib/money";
import { productApi } from "../../api";
import { productKeys } from "../../keys";
import { parsePriceMinor, planPriceEdit } from "../../model/quick-edit";
import type { AdminProduct } from "../../model/types";
import { fetchFreshProduct } from "../../queries";

type Snapshot = [QueryKey, AdminProduct[] | undefined][];

/** Подставить цену в каждый закэшированный список товаров; вернуть снимок для отката. */
function applyOptimistic(qc: QueryClient, p: AdminProduct, priceMinor: number): Snapshot {
  const snap = qc.getQueriesData<AdminProduct[]>({ queryKey: productKeys.root() }).filter(([, data]) => Array.isArray(data));
  for (const [key, data] of snap) qc.setQueryData<AdminProduct[]>(key, data?.map((x) => (x.id === p.id ? { ...x, priceMinor } : x)));
  return snap;
}

function rollback(qc: QueryClient, snap: Snapshot) {
  for (const [key, data] of snap) qc.setQueryData(key, data);
}

/** После 409: нынешняя цена из свежей выгрузки в сообщении; список обновляется. */
async function reportConflict(p: AdminProduct, message: string, refresh: () => void) {
  refresh();
  try {
    const fresh = await fetchFreshProduct(p.id);
    if (!fresh) throw new Error("gone");
    toast.error(`${message}. Цена теперь ${money(fresh.priceMinor, fresh.currency)} — проверьте и повторите.`);
  } catch {
    toast.error(message);
  }
}

export function useQuickEdit(refresh: () => void) {
  const qc = useQueryClient();

  /** true — сохранено (или менять нечего); false — не принято, поле остаётся или откатывается. */
  async function apply(p: AdminProduct, priceMinor: number, undoable = true): Promise<boolean> {
    const plan = planPriceEdit(p, priceMinor);
    if (!plan.ok) {
      toast.error(plan.error);
      return false;
    }
    if (plan.noop) return true;
    const snap = applyOptimistic(qc, p, priceMinor);
    try {
      await productApi.quick(p.id, plan.body);
    } catch (e) {
      rollback(qc, snap);
      const message = errorMessage(e, undefined, "Не удалось сохранить");
      if (hasErrorCode(e, "PRICE_CONFLICT")) await reportConflict(p, message, refresh);
      else toast.error(message);
      return false;
    }
    refresh();
    toast.success(`Цена «${p.title}»: ${money(priceMinor, p.currency)}`, {
      action: undoable ? { label: "Отменить", onClick: () => void apply({ ...p, priceMinor }, p.priceMinor, false) } : undefined,
    });
    return true;
  }

  const savePrice = (p: AdminProduct, raw: string) => {
    const priceMinor = parsePriceMinor(raw);
    if (priceMinor === null) {
      toast.error("Цена — число больше нуля, например 1250 или 1250,50");
      return Promise.resolve(false);
    }
    return apply(p, priceMinor);
  };

  return { savePrice };
}
