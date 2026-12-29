"use client";

import { Globe, Mail } from "lucide-react";
import { Badge } from "@/components/ui/Badge";

/** Where an order was placed (backend `orders.source`). */
type OrderSource = "MINIAPP" | "WEB" | "ADMIN";

/**
 * "Сайт" marker for orders placed on the public website (Mini App orders show nothing);
 * "Гость" — placed there without signing in: the customer is reached by e-mail and phone.
 */
export function SourceBadge({ source, guest, className }: { source?: OrderSource | null; guest?: boolean; className?: string }) {
  if (source !== "WEB") return null;
  return (
    <Badge tone={guest ? "warn" : "info"} className={className}>
      {guest ? <Mail className="h-3 w-3" /> : <Globe className="h-3 w-3" />}
      {guest ? "Гость" : "Сайт"}
    </Badge>
  );
}
