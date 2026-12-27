"use client";

/**
 * Вопрос о согласии: можно ли сообщать TikTok о просмотрах и покупках. Видят его только пришедшие по рекламе TikTok, один
 * раз. Плашка внизу не должна закрыть «Купити» и другие главные кнопки (`data-keep-clear`): пока такая кнопка под ней,
 * плашки нет; появится, когда страницу прокрутят. На оформлении не спрашиваем вовсе.
 */
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { adConsentCell, adVisitCell, asksConsent } from "@shop/customer/ads/tracker";
import { useStoredCell } from "@shop/ui/use-stored-cell";
import { stripLocale } from "@/i18n";
import { useI18n } from "@/i18n/context";
import { ads } from "@/lib/ads";

/** Зазор между плашкой и кнопкой. */
const GAP = 8;

function coversButton(box: DOMRect): boolean {
  return [...document.querySelectorAll("[data-keep-clear]")].some((el) => {
    const r = el.getBoundingClientRect();
    return r.height > 0 && r.bottom > box.top - GAP && r.top < box.bottom + GAP && r.right > box.left && r.left < box.right;
  });
}

const BUTTON =
  "min-h-[44px] rounded-[var(--r)] border border-[var(--line-strong)] bg-[var(--surface)] px-3 font-display text-[14px] font-bold text-[var(--ink)] transition-colors hover:border-[var(--ink)]";

function Banner() {
  const { t, href } = useI18n();
  const box = useRef<HTMLElement>(null);
  const [clear, setClear] = useState(false);

  useEffect(() => {
    let frame = 0;
    const check = () => {
      frame = 0;
      if (box.current) setClear(!coversButton(box.current.getBoundingClientRect()));
    };
    const plan = () => {
      frame ||= requestAnimationFrame(check);
    };
    plan();
    // Кнопки появляются и сдвигаются не только от прокрутки: ответ сервера, загруженное фото, выбор варианта.
    const resize = new ResizeObserver(plan);
    resize.observe(document.body);
    window.addEventListener("scroll", plan, { passive: true });
    window.addEventListener("resize", plan);
    return () => {
      cancelAnimationFrame(frame);
      resize.disconnect();
      window.removeEventListener("scroll", plan);
      window.removeEventListener("resize", plan);
    };
  }, []);

  return (
    <aside
      ref={box}
      aria-label={t("ads.consent.title")}
      inert={!clear}
      className={`fixed bottom-[calc(12px+var(--safe-bottom))] left-3 right-3 z-30 rounded-[var(--r-card)] border border-[var(--line-strong)] bg-[var(--surface-2)] p-4 shadow-[0_18px_44px_-10px_rgba(0,0,0,.8)] transition-opacity duration-200 sm:right-auto sm:max-w-[400px] ${clear ? "opacity-100" : "pointer-events-none opacity-0"}`}
    >
      <p className="font-display text-[15px] font-bold text-[var(--ink)]">{t("ads.consent.title")}</p>
      <p className="mt-1 text-[13px] leading-snug text-[var(--muted)]">
        {t("ads.consent.text")}{" "}
        <Link href={href("/privacy")} className="underline underline-offset-2 hover:text-[var(--ink)]">
          {t("ads.consent.more")}
        </Link>
      </p>
      <div className="mt-3 grid grid-cols-2 gap-2">
        <button type="button" className={BUTTON} onClick={() => ads.consent(false)}>
          {t("ads.consent.no")}
        </button>
        <button type="button" className={BUTTON} onClick={() => ads.consent(true)}>
          {t("ads.consent.yes")}
        </button>
      </div>
    </aside>
  );
}

export function AdConsent() {
  const visit = useStoredCell(adVisitCell);
  const consent = useStoredCell(adConsentCell);
  const path = stripLocale(usePathname());
  if (!asksConsent(visit, consent) || path.startsWith("/checkout")) return null;
  return <Banner key={path} />;
}
