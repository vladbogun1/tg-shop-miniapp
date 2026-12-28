"use client";

/**
 * Лента чата стоит внизу: прокручивается на новое сообщение и остаётся внизу, когда уже показанное подросло
 * (догрузилось фото, карточка товара, строки реквизитов). Человек отлистал вверх — не трогаем.
 */
import { useEffect, type RefObject } from "react";

const NEAR_BOTTOM_PX = 40;

export function useStickToBottom(scrollRef: RefObject<HTMLElement | null>, count: number, paused: RefObject<boolean>) {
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
    if (paused.current) pinned = nearBottom();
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
      if (pinned && !paused.current) toBottom();
    });
    Array.from(el.children).forEach((child) => grown.observe(child));
    el.addEventListener("scroll", onScroll, { passive: true });
    return () => {
      grown.disconnect();
      el.removeEventListener("scroll", onScroll);
    };
  }, [count, scrollRef, paused]);
}
