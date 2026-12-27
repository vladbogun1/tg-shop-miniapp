import { Ban } from "lucide-react";
import type { ReactNode } from "react";
import { Notice } from "./PaymentStates";

export function TimeoutCard(p: { title: string; text: string; children: ReactNode }) {
  return <Notice tone="danger" icon={<Ban className="h-5 w-5" strokeWidth={2} />} {...p} />;
}
