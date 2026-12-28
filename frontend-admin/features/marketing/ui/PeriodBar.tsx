"use client";

import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { kyivToday, PERIOD_OPTIONS, type AdPeriod, type AdPeriodToken } from "../model/period";

/** Выбор периода; «Свой» начинает считать, как только заполнены обе даты. */
export function PeriodBar({ value, onChange }: { value: AdPeriod; onChange: (p: AdPeriod) => void }) {
  const [draft, setDraft] = useState<{ from: string; to: string } | null>(null);
  const custom = draft ?? (value.period === "custom" ? { from: value.from ?? "", to: value.to ?? "" } : null);

  function pick(period: AdPeriodToken) {
    if (period === "custom") {
      setDraft({ from: value.from ?? "", to: value.to ?? kyivToday() });
      return;
    }
    setDraft(null);
    onChange({ period });
  }
  function edit(next: { from: string; to: string }) {
    setDraft(next);
    if (next.from && next.to && next.from <= next.to) onChange({ period: "custom", ...next });
  }

  return (
    <div className="flex min-w-0 flex-col gap-2">
      <SegmentedControl size="sm" options={PERIOD_OPTIONS} value={custom ? "custom" : value.period} onChange={pick} className="self-start" />
      {custom && (
        <div className="grid w-full max-w-[22rem] grid-cols-2 gap-2">
          <Input label="С" type="date" value={custom.from} max={custom.to || kyivToday()} onChange={(e) => edit({ ...custom, from: e.target.value })} />
          <Input label="По" type="date" value={custom.to} min={custom.from || undefined} max={kyivToday()} onChange={(e) => edit({ ...custom, to: e.target.value })} />
        </div>
      )}
    </div>
  );
}
