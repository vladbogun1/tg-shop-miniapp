import type { ReactNode } from "react";
import { Image } from "@/lib/image";

/** Товар одной строкой внутри шторки: картинка, название, справа число. */
export function GoodsRow({ goods, note, children }: { goods: { title: string | null; variant: string | null; picture: string | null }; note?: ReactNode; children: ReactNode }) {
  return (
    <li className="flex items-center gap-3 py-2.5 text-[14px] leading-snug">
      <Image imageKey={goods.picture} alt="" size={120} className="h-11 w-11 shrink-0 rounded-[var(--r-sm)]" />
      <span className="min-w-0 flex-1">
        <span className="block break-words">{goods.title ?? "Без названия"}</span>
        {goods.variant && <span className="block text-[13px] text-[var(--text-muted)]">{goods.variant}</span>}
        {note && <span className="block text-[13px] text-[var(--text-muted)]">{note}</span>}
      </span>
      <span className="tabular shrink-0 text-right font-semibold">{children}</span>
    </li>
  );
}
