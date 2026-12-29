"use client";

import { useConfirm } from "@shop/ui/confirm";
import { useApiMutation } from "@shop/ui/mutation";
import { suppliesApi } from "../../api";
import { supplyKeys } from "../../keys";
import { commandKey } from "../../lanes";

/** Удалить или вернуть прямо из списка: версии там нет, поэтому берём её перед самой командой. */
export function useBin() {
  const confirm = useConfirm();
  const bin = useApiMutation({
    mutationFn: async (v: { id: string; action: "DELETE" | "RESTORE" }) => {
      const { version } = await suppliesApi.one(v.id);
      return suppliesApi.bin(v.id, v.action, { key: commandKey(), version });
    },
    invalidate: [supplyKeys.root()],
    success: (_, v) => (v.action === "DELETE" ? "Поставка удалена. Она в «Отменённых»" : "Поставка восстановлена"),
    errorFallback: "Не получилось. Попробуйте ещё раз",
  });
  return {
    busy: bin.isPending,
    restore: (id: string) => bin.mutate({ id, action: "RESTORE" }),
    remove: async (id: string) => {
      const ok = await confirm({ title: `Удалить поставку №${id}?`, message: "Остатки не изменятся. Вернуть её можно в течение 30 дней.", confirmLabel: "Удалить", danger: true });
      if (ok) bin.mutate({ id, action: "DELETE" });
    },
  };
}
