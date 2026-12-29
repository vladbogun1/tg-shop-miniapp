"use client";

import { Download } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { useApiMutation } from "@shop/ui/mutation";
import { suppliesApi } from "../../api";
import type { SupplyGroup } from "../../model/types";

const KEEP_MS = 10_000;

/** То, что сейчас в списке, таблицей для Excel: строка на каждый товар. */
export function TableButton({ filter }: { filter: { q: string; group: SupplyGroup; supplier: number | null } }) {
  const table = useApiMutation({
    mutationFn: () => suppliesApi.table(filter),
    onSuccess: save,
    errorFallback: "Таблица не скачалась. Попробуйте ещё раз",
  });
  return (
    <Button className="max-sm:ml-auto max-sm:min-w-11 max-sm:gap-0" icon={<Download className="h-4 w-4" />} loading={table.isPending} onClick={() => table.mutate()}>
      <span className="max-sm:sr-only">Скачать таблицу</span>
    </Button>
  );
}

function save(blob: Blob) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = "supplies.csv";
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), KEEP_MS);
}
