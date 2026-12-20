"use client";

import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { Input } from "@/components/ui/Input";
import type { ListingRow } from "../api";
import { bpOf, percentOf } from "../model/format";
import { useExtraMarkup } from "../queries";

/** Доплата к цене одного товара на Розетке сверх цены сайта (после комиссии): «+5 %» — и цена в строке пересчитается. */
export function ExtraMarkupField({ row }: { row: ListingRow }) {
  const save = useExtraMarkup();
  const [value, setValue] = useState(percentOf(row.extraMarkupBp));
  const bp = bpOf(value);
  const changed = bp !== null && bp !== row.extraMarkupBp;

  return (
    <div className="flex items-end gap-1">
      <div className="w-[88px]">
        <Input
          aria-label="Доплата к цене на Розетке, %"
          title="Доплата сверх цены сайта, %"
          inputMode="decimal"
          value={value}
          onChange={(e) => setValue(e.target.value)}
          error={bp === null ? "0…100" : undefined}
        />
      </div>
      <span className="pb-2.5 text-[12px] text-[var(--text-faint)]">%</span>
      {changed && (
        <Button variant="surface" size="sm" loading={save.isPending} onClick={() => bp !== null && save.mutate({ id: row.id, bp })}>
          OK
        </Button>
      )}
    </div>
  );
}
