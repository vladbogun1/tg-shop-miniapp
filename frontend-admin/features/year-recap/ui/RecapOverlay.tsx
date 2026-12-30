"use client";

import { X } from "lucide-react";
import { useEffect, useRef, useState, type RefObject } from "react";
import { createPortal } from "react-dom";
import { useOverlayLayer } from "@shop/ui/overlay/overlay-stack";
import { useDialogFocus } from "@shop/ui/overlay/use-dialog-focus";
import { RECAP_YEAR, useRecapPage } from "../queries";

const CLOSE_MESSAGE = "year-recap:close";

/**
 * Итоги поверх всей админки. Страница готовая и самодостаточная, поэтому живёт в песочнице: скрипты ей можно, а до
 * админки (токен, хранилище, DOM) ей не дотянуться. Закрывается она сама — сообщением; Esc, пока фокус внутри, тоже её.
 */
export function RecapOverlay({ onClose }: { onClose: () => void }) {
  const page = useRecapPage();
  const frame = useRef<HTMLIFrameElement>(null);
  const focusRef = useDialogFocus();
  useOverlayLayer(true, onClose);

  useEffect(() => {
    const onMessage = (e: MessageEvent) => {
      if (e.data === CLOSE_MESSAGE && frame.current && e.source === frame.current.contentWindow) onClose();
    };
    window.addEventListener("message", onMessage);
    return () => window.removeEventListener("message", onMessage);
  }, [onClose]);

  return createPortal(
    <div
      ref={focusRef}
      role="dialog"
      aria-modal="true"
      aria-label={`Итоги ${RECAP_YEAR} года`}
      data-testid="year-recap"
      className="fixed inset-0 z-[300]"
    >
      {page.data ? (
        <RecapFrame html={page.data.html ?? ""} frame={frame} />
      ) : (
        <div className="grid h-full place-items-center bg-black/85 px-6 text-center">
          <button type="button" onClick={onClose} aria-label="Закрыть" className="absolute right-3 grid h-12 w-12 place-items-center text-[var(--text)]" style={{ top: "calc(8px + var(--safe-top))" }}>
            <X className="h-6 w-6" />
          </button>
          {page.isError ? (
            <button type="button" onClick={() => void page.refetch()} className="min-h-11 text-[15px] text-[var(--text)] underline underline-offset-4">
              Итоги не загрузились. Повторить
            </button>
          ) : (
            <p role="status" className="text-[15px] text-[var(--text)]">Загружаем итоги…</p>
          )}
        </div>
      )}
    </div>,
    document.body,
  );
}

function RecapFrame({ html, frame }: { html: string; frame: RefObject<HTMLIFrameElement | null> }) {
  // Один раз на открытие: новая строка в srcDoc перезагрузила бы рамку посреди просмотра.
  const [doc] = useState(() => withSafeArea(html));
  return (
    <iframe
      ref={frame}
      title={`Итоги ${RECAP_YEAR} года`}
      sandbox="allow-scripts"
      allow="autoplay"
      srcDoc={doc}
      onLoad={(e) => e.currentTarget.focus()}
      className="block h-full w-full border-0"
      // Разная цветовая схема страницы и рамки = непрозрачный белый фон рамки.
      style={{ colorScheme: "normal", background: "transparent" }}
    />
  );
}

/** Внутри рамки env(safe-area-inset-*) равен нулю: отступы под вырез и полоску «домой» сообщаем странице сами. */
function withSafeArea(html: string): string {
  const probe = document.createElement("div");
  probe.style.cssText = "position:fixed;visibility:hidden;padding:var(--safe-top) 0 var(--safe-bottom)";
  document.body.append(probe);
  const { paddingTop, paddingBottom } = getComputedStyle(probe);
  const css = `:root{--safe-top:${paddingTop};--safe-bottom:${paddingBottom}}`;
  probe.remove();
  return html.replace("<head>", `<head><style>${css}</style>`);
}
