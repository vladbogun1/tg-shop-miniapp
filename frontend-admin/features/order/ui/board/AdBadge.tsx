"use client";

import { Megaphone } from "lucide-react";
import { formatShortDateTime } from "@shop/core/time";
import { Badge } from "@/components/ui/Badge";
import { useAdMark } from "../../queries/ad-mark";

/** «Реклама»: заказ пришёл по рекламной ссылке; какой — в подсказке, `named` показывает её название сразу. */
export function AdBadge({ orderId, named = false, className }: { orderId: string; named?: boolean; className?: string }) {
  const mark = useAdMark(orderId);
  if (!mark) return null;
  return (
    <span title={`${mark.name}. Перешёл ${formatShortDateTime(mark.clickedAt)}`} className="inline-flex min-w-0">
      <Badge tone="accent" className={className}>
        <Megaphone className="h-3 w-3 shrink-0" />
        <span className="max-w-[180px] truncate">{named ? mark.name : "Реклама"}</span>
      </Badge>
    </span>
  );
}
