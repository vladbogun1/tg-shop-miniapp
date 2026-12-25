"use client";

import { useSyncExternalStore } from "react";

const NO_SUBSCRIBE = () => () => {};

/**
 * Значение, которое известно только в браузере (сезон по дате страницы, запомненный пользователь, query в адресе),
 * без `useEffect(() => setX(read()), [])`. Сервер и гидрация получают `serverValue`, дальше — `read()`.
 * `read` обязана возвращать примитив или стабильную ссылку: новый объект на каждый вызов зациклит рендер.
 */
export function useClientValue<T>(read: () => T, serverValue: T): T {
  return useSyncExternalStore(NO_SUBSCRIBE, read, () => serverValue);
}
