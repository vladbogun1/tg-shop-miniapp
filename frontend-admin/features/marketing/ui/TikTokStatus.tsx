import { cn } from "@/lib/cn";
import type { AdReport } from "../model/types";

/** Что с отправкой покупок в TikTok: без неё его алгоритм не знает, кто купил, и не ищет похожих. */
function state(r: AdReport): { dot: string; text: string } {
  if (!r.tiktokEvents) return { dot: "bg-[var(--text-faint)]", text: "Отправка покупок в TikTok выключена. Переходы и заказы здесь считаются и без неё." };
  if (r.eventsFailed > 0) return { dot: "bg-[var(--danger)]", text: `TikTok не принял событий: ${r.eventsFailed}. Покажите это разработчику.` };
  if (r.eventsWaiting > 50) return { dot: "bg-[var(--warn)]", text: `В очереди на отправку в TikTok: ${r.eventsWaiting}. Уйдут сами.` };
  return { dot: "bg-[var(--ok)]", text: "Покупки отправляются в TikTok (только тех, кто разрешил)." };
}

export function TikTokStatus({ report }: { report: AdReport }) {
  const s = state(report);
  return (
    <p className="flex min-w-0 items-start gap-2 text-[12.5px] leading-snug text-[var(--text-muted)]">
      <span aria-hidden className={cn("mt-[5px] h-2 w-2 shrink-0 rounded-full", s.dot)} />
      {s.text}
    </p>
  );
}
