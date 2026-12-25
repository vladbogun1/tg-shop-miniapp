"use client";

import { useState, type Dispatch, type SetStateAction } from "react";

/**
 * Состояние, которое сбрасывается, когда меняется `source` (проп, id записи, ключ открытия) — без
 * `useEffect(() => setX(init), [source])`: сброс происходит прямо во время рендера (приём из документации React
 * «adjusting state when a prop changes»), экран не успевает показать старое значение.
 *
 *  - `source` сравнивается по `Object.is` — давайте примитив или стабильную ссылку (id, ключ, `data` запроса);
 *    `data ?? []`, `.filter()` или литерал объекта здесь зациклят рендер.
 *  - `init` — чистая функция; побочные эффекты старого эффекта (фокус, запись в хранилище) остаются в эффекте.
 *  - A → B → A сбрасывает дважды (как повторный запуск эффекта).
 */
export function useStateFrom<T>(source: unknown, init: () => T): [T, Dispatch<SetStateAction<T>>] {
  const [state, setState] = useState<T>(init);
  const [seen, setSeen] = useState<unknown>(source);
  if (!Object.is(seen, source)) {
    setSeen(source);
    setState(init());
  }
  return [state, setState];
}
