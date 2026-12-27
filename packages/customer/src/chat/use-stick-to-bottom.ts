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
    const toBottom = () => {
      el.scrollTop = el.scrollHeight;
    };
    const nearBottom = () => el.scrollHeight - el.scrollTop - el.clientHeight < NEAR_BOTTOM_PX;
    let pinned = true;
    if (paused.current) pinned = nearBottom();
    else toBottom();
    const onScroll = () => {
      pinned = nearBottom();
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
