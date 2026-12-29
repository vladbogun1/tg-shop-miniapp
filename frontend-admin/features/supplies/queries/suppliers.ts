"use client";

import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { hasErrorCode } from "@shop/core/errors";
import { QUERY_PRESETS } from "@shop/core/query";
import { useApiMutation } from "@shop/ui/mutation";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import { commandKey } from "../lanes";
import type { SupplierCard, SupplierEdit } from "../model/types";

export function useSupplierBook(archived: boolean) {
  return useQuery({ queryKey: supplyKeys.supplierBook(archived), queryFn: () => suppliesApi.supplierBook(archived), ...QUERY_PRESETS.list });
}

/** Завести, переименовать, убрать в архив. Второй админ мог опередить: тогда список перечитывается, а правка не проходит. */
export function useSupplierActions(onDone: () => void) {
  const client = useQueryClient();
  const [command, setCommand] = useState({ of: "", key: "" });
  const save = useApiMutation({
    mutationFn: ({ of, body, key }: { of: SupplierCard | null; body: Omit<SupplierEdit, "expectedStamp">; key: string }) =>
      of ? suppliesApi.changeSupplier(of.id, { ...body, expectedStamp: of.stamp }, key) : suppliesApi.addSupplier({ name: body.name ?? "", note: body.note }, key),
    invalidate: [supplyKeys.suppliers()],
    errorFallback: "Не получилось сохранить поставщика",
    onSuccess: onDone,
    onError: (e) => {
      if (hasErrorCode(e, "SUPPLIER_CHANGED")) void client.invalidateQueries({ queryKey: supplyKeys.suppliers() });
    },
  });
  const send = (of: SupplierCard | null, body: Omit<SupplierEdit, "expectedStamp">) => {
    const said = JSON.stringify([of?.id, of?.stamp, body]);
    const key = command.of === said ? command.key : commandKey();
    setCommand({ of: said, key });
    save.mutate({ of, body, key });
  };
  return { busy: save.isPending, send };
}
