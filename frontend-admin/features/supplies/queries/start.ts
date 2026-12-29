"use client";

import { useQueryClient } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useApiMutation } from "@shop/ui/mutation";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import { commandKey } from "../lanes";
import type { SupplyWish } from "../model/types";

export type SupplyStart = { goods: SupplyWish[] } | { copyOf: string };

/** Новый черновик без скринов: из выбранных товаров или как другая поставка. Созданный сразу открывается. */
export function useStartSupply() {
  const router = useRouter();
  const client = useQueryClient();
  // Ключ держится, пока просят то же самое: повтор после обрыва связи не создаст вторую поставку.
  const [command, setCommand] = useState({ of: "", key: "" });
  const create = useApiMutation({
    mutationFn: ({ what, key }: { what: SupplyStart; key: string }) => ("goods" in what ? suppliesApi.createWithGoods(what.goods, key) : suppliesApi.copy(what.copyOf, key)),
    errorFallback: "Не получилось создать поставку",
    onSuccess: (made) => {
      void client.invalidateQueries({ queryKey: supplyKeys.lists() });
      router.push(`/supplies/${made.id}`);
    },
  });
  const start = (what: SupplyStart) => {
    const of = JSON.stringify(what);
    const key = command.of === of ? command.key : commandKey();
    setCommand({ of, key });
    create.mutate({ what, key });
  };
  return { busy: create.isPending || create.isSuccess, start };
}
