"use client";

/**
 * Разбор и строки копирования нужны только открытому чату, а сам чат лежит в стартовом бандле заказа и товара.
 * Поэтому текст сообщения виден сразу обычным, а копирование, ссылки и карточки догружаются отдельным куском.
 * Кусок не загрузился — остаётся обычный текст (сигнал скрипту восстановления — как у остальных ленивых кусков).
 */
import { lazy, Suspense, type ComponentType, type ReactNode } from "react";
import { withChunkStub } from "../chunk-stub";

type TextProps = { text: string };

function PlainText({ text }: TextProps) {
  return <div className="whitespace-pre-wrap break-words text-[14px] leading-snug">{text}</div>;
}

export function lazyMessageText(load: () => Promise<ComponentType<TextProps>>): (p: TextProps) => ReactNode {
  const Rich = lazy(() => withChunkStub(load(), PlainText as unknown as () => ReactNode).then((c) => ({ default: c })));
  return function MessageText({ text }: TextProps) {
    return (
      <Suspense fallback={<PlainText text={text} />}>
        <Rich text={text} />
      </Suspense>
    );
  };
}
