import type { ReactNode } from "react";
import { Image } from "@/lib/image";

/** О какой вещи речь: светлая карточка в начале окна. */
export function Thing({ goods, children }: { goods: { title: string; variant: string | null; picture: string | null }; children?: ReactNode }) {
  return (
    <div className="flex items-start gap-3 rounded-[var(--r-lg)] bg-[#FAFAFA] p-3 text-[#232326]">
      <Image imageKey={goods.picture} alt="" size={200} className="h-16 w-16 shrink-0 rounded-[var(--r-md)]" />
      <div className="min-w-0 text-[13px] leading-snug text-[#6D6D73]">
        <b className="block break-words text-[14px] text-[#232326]">{goods.title}</b>
        {goods.variant && <span className="block">{goods.variant}</span>}
        {children}
      </div>
    </div>
  );
}
