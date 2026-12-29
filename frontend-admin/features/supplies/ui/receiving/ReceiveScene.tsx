"use client";

/**
 * Приход на весь экран: товары по одному переходят от поставщика в магазин. «Принято» появляется, только когда
 * сервер ответил; пока ответа нет — «Зачисляем». Двигаем только transform и opacity.
 */
import { Check, CloudOff, Pause } from "lucide-react";
import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { Button } from "@shop/ui/admin-button";
import { useDialogFocus, useOverlayLayer } from "@shop/ui/overlay";
import { useMediaQuery } from "@shop/ui/use-media";
import { plural, units } from "../../model/format";
import type { PlanItem } from "../../model/receipt";
import type { Receiving } from "../../queries/receiving";

const ROW = 96;
/** Длинную коробку целиком не проигрываем: человек уже видел её на прошлом шаге. */
const SHOWN = 12;
const START_MS = 320;
const DONE_MS = 1300;
const LEAVE_MS = 520;

export function ReceiveScene({ now, onRetry, onLeave, onClose }: { now: Receiving; onRetry: () => void; onLeave: () => void; onClose: () => void }) {
  const calm = useMediaQuery("(prefers-reduced-motion: reduce)", false);
  const { plan, state } = now;
  const items = plan.items.slice(0, SHOWN);
  const [step, setStep] = useState(0);
  const [leaving, setLeaving] = useState(false);
  const last = calm ? 0 : items.length;
  const done = state === "done" && step >= last;
  const failed = state === "failed";
  const focus = useDialogFocus();

  const skip = () => {
    if (failed) return;
    if (done) setLeaving(true);
    else setStep(last);
  };
  useOverlayLayer(true, skip);

  useEffect(() => {
    if (step >= last || failed) return;
    const pace = Math.max(130, Math.min(400, 1800 / last));
    const timer = window.setTimeout(() => setStep((s) => s + 1), step === 0 ? START_MS : pace);
    return () => window.clearTimeout(timer);
  }, [step, last, failed]);
  useEffect(() => {
    if (!done || leaving) return;
    const timer = window.setTimeout(() => setLeaving(true), DONE_MS);
    return () => window.clearTimeout(timer);
  }, [done, leaving]);
  useEffect(() => {
    if (!leaving) return;
    const timer = window.setTimeout(onClose, calm ? 0 : LEAVE_MS);
    return () => window.clearTimeout(timer);
  }, [leaving, calm, onClose]);

  return createPortal(
    <div
      ref={focus}
      role="dialog"
      aria-modal="true"
      aria-label="Приход коробки"
      tabIndex={-1}
      onClick={skip}
      style={{ transitionDuration: `${LEAVE_MS}ms` }}
      className={cn(
        "fixed inset-0 z-[200] flex flex-col items-center overflow-hidden bg-[#0E0E10] bg-[radial-gradient(ellipse_80%_50%_at_75%_45%,rgba(34,197,94,.1),transparent_70%)] px-4 pb-[calc(16px+var(--safe-bottom))] pt-[calc(24px+var(--safe-top))] outline-none transition-transform ease-[cubic-bezier(.6,0,.2,1)] motion-reduce:transition-none",
        leaving && "-translate-y-[102%]",
      )}
    >
      <div className="flex w-full max-w-[760px] flex-1 flex-col">
        <div role="status" className="text-center">
          <span className="text-[13px] text-[var(--text-muted)]">Коробка №{plan.no}</span>
          <h2 className="font-display text-[clamp(20px,5vw,28px)] font-bold leading-tight">{failed ? "Связь пропала" : done ? (plan.accepted > 0 ? "Принято" : "Сохранено") : "Зачисляем"}</h2>
        </div>
        {failed ? <Failed onRetry={onRetry} onLeave={onLeave} /> : done ? <Done accepted={plan.accepted} putAside={plan.putAside} /> : <Belt items={items} step={calm ? items.length : step} more={plan.items.length - items.length} />}
      </div>
    </div>,
    document.body,
  );
}

function Belt({ items, step, more }: { items: readonly PlanItem[]; step: number; more: number }) {
  const at = Math.min(step, items.length - 1);
  return (
    <div className="relative mt-6 flex-1 overflow-hidden [mask-image:linear-gradient(transparent,#000_14%,#000_86%,transparent)]">
      <div className="absolute inset-x-0 top-1/2 transition-transform duration-300 ease-out motion-reduce:transition-none" style={{ transform: `translateY(${-(at + 0.5) * ROW}px)` }}>
        {items.map((it, i) => (
          <BeltRow key={it.goods} item={it} arrived={i < step} current={i === step} />
        ))}
      </div>
      {more > 0 && <span className="absolute inset-x-0 bottom-0 text-center text-[13px] text-[var(--text-muted)]">и ещё {more}</span>}
    </div>
  );
}

function BeltRow({ item, arrived, current }: { item: PlanItem; arrived: boolean; current: boolean }) {
  const moved = arrived || current;
  const goes = item.accepted > 0;
  return (
    <div style={{ height: ROW }} className={cn("py-1.5 transition-opacity duration-300", moved ? "opacity-100" : "opacity-40")}>
      <div className="relative grid h-full grid-cols-[minmax(0,1fr)_28px_minmax(0,1fr)] md:grid-cols-[minmax(0,1fr)_42px_minmax(0,1fr)]">
        <div className="flex items-center rounded-[var(--r-lg)] bg-[#FAFAFA] pl-[66px] pr-2 text-[#1B1B1D] md:pl-[78px]">
          <span className="line-clamp-3 min-w-0 break-words text-[12px] font-semibold leading-snug md:text-[14px]">{item.title}</span>
        </div>
        <span aria-hidden className="grid place-items-center text-[var(--text-muted)]">
          →
        </span>
        <div className={cn("flex items-center justify-end rounded-[var(--r-lg)] border border-[var(--line-strong)] bg-[var(--surface-2)] pr-3", arrived && (goes ? "border-[#2F5A41]" : "border-[#77542A]"))}>
          <span className={cn("tabular font-display text-[19px] font-bold transition-opacity duration-200 md:text-[22px]", moved ? "opacity-100" : "opacity-0", goes ? "text-[#54D98A]" : "text-[#F6B84B]")}>{goes ? `+${item.accepted}` : <span className="text-[13px]">Отложено</span>}</span>
        </div>
        {/* Обёртка во всю строку: её сдвиг на половину ширины ставит фото ровно на то же место справа. */}
        <span
          aria-hidden
          className={cn(
            "pointer-events-none absolute inset-0 flex items-center pl-2.5 transition-transform duration-300 ease-[cubic-bezier(.3,.8,.3,1)] motion-reduce:transition-none",
            moved && "translate-x-[calc(50%+14px)] md:translate-x-[calc(50%+21px)]",
          )}
        >
          <Image imageKey={item.picture} alt="" size={200} className="h-[46px] w-[46px] rounded-[var(--r-md)] md:h-[54px] md:w-[54px]" />
        </span>
      </div>
    </div>
  );
}

function Done({ accepted, putAside }: { accepted: number; putAside: number }) {
  const good = accepted > 0;
  return (
    <div className="flex flex-1 flex-col items-center justify-center gap-4 text-center">
      <span className={cn("grid h-[104px] w-[104px] place-items-center rounded-full text-[#0E0E10] motion-safe:animate-[tab-in_.35s_ease-out]", good ? "bg-[#54D98A]" : "bg-[#F6B84B]")}>
        {good ? <Check className="h-14 w-14" strokeWidth={3} aria-hidden /> : <Pause className="h-12 w-12" aria-hidden />}
      </span>
      <b className="text-[17px]">{good ? `${units(accepted)} на складе` : "На склад ничего не зачислено"}</b>
      {putAside > 0 && (
        <span className="text-[14px] text-[#F6B84B]">
          Отдельно {plural(putAside, "отложена", "отложены", "отложено")} {units(putAside)}
        </span>
      )}
    </div>
  );
}

function Failed({ onRetry, onLeave }: { onRetry: () => void; onLeave: () => void }) {
  return (
    <div className="mx-auto flex max-w-[420px] flex-1 flex-col items-center justify-center gap-4 text-center">
      <CloudOff className="h-14 w-14 text-[#F6B84B]" aria-hidden />
      <p className="text-[14px] leading-snug text-[var(--text-muted)]">Мы не знаем, успела ли коробка зачислиться. Повторите: второй раз она не зачислится.</p>
      <Button data-autofocus variant="accent" size="lg" className="w-full" onClick={onRetry}>
        Повторить
      </Button>
      <Button variant="ghost" size="lg" className="w-full" onClick={onLeave}>
        Вернуться к коробке
      </Button>
    </div>
  );
}
