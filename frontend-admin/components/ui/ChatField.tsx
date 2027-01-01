"use client";

/**
 * Поле ответа в чатах админки (заказ и поддержка): рамка, в ней текст на всю ширину и ряд кнопок под ним.
 * Поле растёт вместе с текстом до потолка, дальше прокручивается; «Развернуть» открывает его на весь чат
 * (Esc, «Назад» на телефоне, повторное нажатие или пустое поле после отправки сворачивают). Что и когда отправлять, решает чат.
 *
 * Высоту держит CSS-двойник текста (`::after` с тем же шрифтом и отступами), а не замер через
 * `height: auto`: от него поле на миг схлопывалось при каждом нажатии и лента чата съезжала.
 *
 * Развёрнутое поле лежит поверх ленты, поэтому корень чата должен быть `relative`; на телефоне оно занимает весь
 * видимый экран. --kb-inset / --vv-h ставит AppRuntime: на iPhone клавиатура накрывает страницу, а не сжимает её.
 */
import { Maximize2, Minimize2 } from "lucide-react";
import { useEffect, useState, type ComponentPropsWithoutRef, type ReactNode, type Ref } from "react";
import { useBackToClose, useOverlayLayer } from "@shop/ui/overlay";
import { useMediaQuery } from "@shop/ui/use-media";
import { cn } from "@/lib/cn";

/** Общее для текста и его двойника: разойдутся — строки перенесутся по-разному и низ текста спрячется. */
const TEXT_BOX =
  "px-3.5 pt-3 pb-1.5 text-[14px] leading-5 pointer-coarse:text-[16px] pointer-coarse:leading-[22px] whitespace-pre-wrap break-words";

/** Двойник текста. На телефоне он чуть уже: iOS добавляет тексту в поле свои 3px по бокам. */
const TEXT_TWIN =
  "after:invisible after:block after:content-[attr(data-value)_'_'] after:px-3.5 after:pt-3 after:pb-1.5 after:text-[14px] after:leading-5 after:whitespace-pre-wrap after:break-words pointer-coarse:after:px-[17px] pointer-coarse:after:text-[16px] pointer-coarse:after:leading-[22px]";

/** Кнопка внутри рамки: без своей обводки, чтобы рамка читалась как одно поле. */
export const CHAT_TOOL =
  "nb-press grid h-10 w-10 shrink-0 place-items-center rounded-[var(--r-sm)] text-[var(--text-muted)] transition-colors hover:bg-[var(--surface-3)] hover:text-[var(--text)] disabled:opacity-50 pointer-coarse:h-11 pointer-coarse:w-11";

/** Курсор в конец текста, и этот конец виден (после вставки шаблона). */
export function focusEnd(el: HTMLTextAreaElement | null) {
  if (!el) return;
  el.focus();
  el.setSelectionRange(el.value.length, el.value.length);
  el.scrollTop = el.scrollHeight;
}

export function ChatField({
  value,
  reply,
  tools,
  send,
  inputRef,
  ...input
}: Omit<ComponentPropsWithoutRef<"textarea">, "value" | "className" | "rows"> & {
  value: string;
  /** Полоска «Ответ · имя» над полем: видна и в развёрнутом. */
  reply?: ReactNode;
  /** Кнопки слева под текстом (CHAT_TOOL). */
  tools: ReactNode;
  /** Кнопка отправки справа. */
  send: ReactNode;
  inputRef?: Ref<HTMLTextAreaElement>;
}) {
  const [expanded, setExpanded] = useState(false);
  // На телефоне развёрнутое поле — целый экран (max-sm ниже), «Назад» закрывает его, а не карточку под ним.
  const phone = useMediaQuery("(max-width: 639.98px)", false);
  const collapse = useBackToClose(expanded && phone, () => setExpanded(false), { marker: "chatField" });
  // Esc сначала сворачивает поле и только потом закрывает карточку.
  useOverlayLayer(expanded, collapse, { lockScroll: false });
  // Поле опустело после отправки — сворачиваем. Стёрли руками — тоже: писать снова с одной строки.
  useEffect(() => {
    if (!value) collapse();
  }, [value, collapse]);

  const toggleLabel = expanded ? "Свернуть поле" : "Развернуть поле";
  const ToggleIcon = expanded ? Minimize2 : Maximize2;

  return (
    <>
      {/* В обычном виде полоска снаружи: внутри она отнимала бы у текста его минимальную высоту. */}
      {!expanded && reply}
      <div
        className={cn(
          expanded
            ? "absolute inset-x-0 top-0 bottom-[var(--kb-inset,0px)] z-20 flex flex-col bg-[var(--surface)] max-sm:fixed max-sm:top-auto max-sm:z-[130] max-sm:h-[var(--vv-h,100%)] max-sm:p-3 max-sm:pt-[calc(12px+var(--safe-top))] max-sm:pb-[calc(12px+var(--safe-bottom))]"
            : // Не больше 60 % чата и сжимается: в низком окне и над клавиатурой лента остаётся видна.
              "mt-2 mb-[var(--kb-inset,0px)] flex max-h-[60%] min-h-[104px] flex-col"
        )}
      >
        {expanded && reply}
        <div className={cn("flex min-h-0 flex-col rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] transition-[border-color,box-shadow] hover:border-[var(--border-2)] focus-within:border-[var(--accent)] focus-within:shadow-[var(--ring-accent)]", expanded && "flex-1")}>
          <div
            data-value={value}
            className={cn(
              "relative min-h-0",
              expanded
                ? "flex-1"
                : cn("max-h-[clamp(128px,36vh,320px)] overflow-hidden", TEXT_TWIN)
            )}
          >
            <textarea
              {...input}
              ref={inputRef}
              value={value}
              rows={1}
              className={cn(
                TEXT_BOX,
                "thin-scroll absolute inset-0 h-full w-full resize-none overscroll-contain border-0 bg-transparent text-[var(--text)] outline-none placeholder:truncate placeholder:text-[var(--text-faint)]"
              )}
            />
          </div>
          <div className="flex shrink-0 items-center gap-0.5 p-1">
            {tools}
            <button
              type="button"
              // Не забираем фокус: на телефоне иначе закрылась бы клавиатура.
              onMouseDown={(e) => e.preventDefault()}
              onClick={() => (expanded ? collapse() : setExpanded(true))}
              aria-label={toggleLabel}
              aria-pressed={expanded}
              title={toggleLabel}
              className={cn(CHAT_TOOL, "ml-auto mr-1")}
            >
              <ToggleIcon className="h-[18px] w-[18px]" />
            </button>
            {send}
          </div>
        </div>
      </div>
    </>
  );
}
