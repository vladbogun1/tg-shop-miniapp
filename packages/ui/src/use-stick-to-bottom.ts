"use client";

/**
 * Лента чата стоит внизу: прокручивается на новое сообщение и остаётся внизу, когда уже показанное подросло
 * (догрузилось фото, карточка товара, строки реквизитов) или сжалось само окно (клавиатура, плашка ответа). Человек отлистал вверх — не трогаем.
 */
import { useEffect, type RefObject } from "react";

const NEAR_BOTTOM_PX = 40;

/** `key` меняется, когда ленту надо снова поставить вниз (новое сообщение, другой чат); `paused` — идёт подгрузка старых. */
export function useStickToBottom(scrollRef: RefObject<HTMLElement | null>, key: string | number, paused?: RefObject<boolean>) {
  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    const bottomNow = () => el.scrollHeight - el.clientHeight;
    // Где был низ, когда лента на нём стояла: от этой точки меряем, ушёл ли человек вверх.
    let bottom = bottomNow();
    const toBottom = () => {
      el.scrollTop = el.scrollHeight;
      bottom = bottomNow();
    };
    const nearBottom = () => bottomNow() - el.scrollTop < NEAR_BOTTOM_PX;
    let pinned = true;
    if (paused?.current) pinned = nearBottom();
    else toBottom();
    // Событие от нашей же прокрутки приходит позже и может застать уже подросшую ленту: «не внизу» само по себе
    // не значит, что человек отлистал. А WebKit при перерисовке сам сдвигает прокрутку на несколько пикселей вверх.
    // Поэтому отпускаем, только когда ушли вверх от прежнего низа дальше порога.
    const onScroll = () => {
      if (nearBottom()) {
        pinned = true;
        bottom = bottomNow();
      } else if (bottom - el.scrollTop >= NEAR_BOTTOM_PX) pinned = false;
    };
    const grown = new ResizeObserver(() => {
      if (pinned && !paused?.current) toBottom();
    });
    grown.observe(el);
    Array.from(el.children).forEach((child) => grown.observe(child));
    el.addEventListener("scroll", onScroll, { passive: true });
    return () => {
      grown.disconnect();
      el.removeEventListener("scroll", onScroll);
    };
  }, [key, scrollRef, paused]);
}
