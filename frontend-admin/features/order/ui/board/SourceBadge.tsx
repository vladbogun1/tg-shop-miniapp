"use client";

import { Globe, ShoppingBag } from "lucide-react";
import { Badge } from "@/components/ui/Badge";

/** Where an order was placed (backend `orders.source`). */
type OrderSource = "MINIAPP" | "WEB" | "ADMIN" | "ROZETKA";

/** "Сайт" / "Розетка" marker on the order card (Mini App and admin orders show nothing). */
export function SourceBadge({ source, className }: { source?: OrderSource | null; className?: string }) {
  if (source === "WEB") {
    return (
      <Badge tone="info" className={className}>
        <Globe className="h-3 w-3" />
        Сайт
      </Badge>
    );
  }
  if (source === "ROZETKA") {
    return (
      <Badge tone="ok" className={className}>
        <ShoppingBag className="h-3 w-3" />
        Розетка
      </Badge>
    );
  }
  return null;
}
