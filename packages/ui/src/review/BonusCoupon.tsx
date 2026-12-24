"use client";

import { m } from "framer-motion";
import { cn } from "../cn";

export interface BonusCouponProps {
  /** «Скидка на следующий заказ» */
  title: string;
  /** Крупно: «до 100 ₴» */
  amount: string;
  /** Рядом: «−5%» */
  percent: string | null;
  /** Ступени скидки по порядку: «40 ₴», «100 ₴» … */
  steps: string[];
  /** Сколько ступеней уже даёт промокод (сплошная заливка) и сколько даст заполненное (полосатая). */
  reached: number;
  expected: number;
  /** Что с этой цифрой сейчас и как получить больше. */
  status: string;
  next: string | null;
}

/** Вырезы по бокам, как у отрывного билета. */
const NOTCH = "radial-gradient(circle 9px at 0 100%,#0000 97%,#000) left top/51% calc(100% - 46px) no-repeat,radial-gradient(circle 9px at 100% 100%,#0000 97%,#000) right top/51% calc(100% - 46px) no-repeat";
const NOTCH_BOTTOM = "radial-gradient(circle 9px at 0 0,#0000 97%,#000) left bottom/51% 46px no-repeat,radial-gradient(circle 9px at 100% 0,#0000 97%,#000) right bottom/51% 46px no-repeat";
const MASK = `${NOTCH},${NOTCH_BOTTOM}`;

/** Белый текст лежит и на заливке, и на пустой части, поэтому оранжевый здесь тёмный, а ярким остаётся только край. */
const SOLID = "linear-gradient(90deg,#8f3600,#b84700)";
const STRIPED = "repeating-linear-gradient(-55deg,#7a3208 0 9px,#54280f 9px 18px)";

function Fill({ share, background }: { share: number; background: string }) {
  return (
    <span
      aria-hidden
      className="absolute inset-y-0 left-0 -z-10 transition-[width] duration-500 ease-out motion-reduce:transition-none"
      style={{ width: `calc(100% * ${share})`, background, borderRight: share > 0 && share < 1 ? "2px solid var(--accent)" : undefined }}
    />
  );
}

/** Купон скидки, который заряжается по мере отзывов: цифра и заливка меняются вместе с формой, ещё до отправки. */
export function BonusCoupon({ title, amount, percent, steps, reached, expected, status, next }: BonusCouponProps) {
  return (
    <div className="relative isolate overflow-hidden rounded-[14px] bg-[#26262a] text-white" style={{ WebkitMask: MASK, mask: MASK }}>
      <Fill share={expected / steps.length} background={STRIPED} />
      <Fill share={reached / steps.length} background={SOLID} />
      <div className="px-4 pb-3 pt-3.5">
        <p className="text-[13px] font-semibold">{title}</p>
        <p className="mt-0.5 flex items-baseline gap-2.5">
          <m.span
            key={amount}
            initial={{ scale: 1.18 }}
            animate={{ scale: 1 }}
            transition={{ type: "spring", stiffness: 420, damping: 16 }}
            className="origin-left whitespace-nowrap font-display text-[40px] font-extrabold max-[359px]:text-[32px] leading-[1.1] tabular-nums"
          >
            {amount}
          </m.span>
          {percent && <span className="font-display text-[17px] font-bold tabular-nums">{percent}</span>}
        </p>
        <div aria-live="polite" className="mt-1 min-h-[40px] text-[13px] leading-[20px]">
          <p className="font-semibold">{status}</p>
          {next && <p className="text-white/85">{next}</p>}
        </div>
      </div>
      <ol aria-hidden className="flex h-[46px] items-center border-t border-dashed border-white/25">
        {steps.map((step, i) => (
          <li
            key={step}
            className={cn(
              "flex-1 whitespace-nowrap px-1 text-center font-display text-[13px] font-bold tabular-nums transition-opacity",
              i > 0 && "border-l border-white/15",
              i < expected ? "opacity-100" : "opacity-60"
            )}
          >
            {step}
          </li>
        ))}
      </ol>
    </div>
  );
}
