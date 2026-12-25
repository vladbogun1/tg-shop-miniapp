"use client";

import { useState } from "react";

/**
 * Реакция на смену значения прямо во время рендера: `onChange(next, prev)` вызывается один раз на каждую
 * смену (первый рендер не считается) и может только вызывать `setState` этого же компонента — приём React
 * «adjusting state when a prop changes». Замена `useEffect(() => { if (x) setY(...) }, [x])`: экран не успевает
 * отрисовать промежуточное состояние. Побочные эффекты (сеть, хранилище, DOM) остаются в эффекте.
 */
export function useOnChange<T>(value: T, onChange: (next: T, prev: T) => void): void {
  const [prev, setPrev] = useState(value);
  if (!Object.is(prev, value)) {
    setPrev(value);
    onChange(value, prev);
  }
}

/** То же для нескольких значений: срабатывает, когда изменилось хотя бы одно (сравнение `Object.is` по позициям). */
export function useOnDepsChange(deps: readonly unknown[], onChange: () => void): void {
  const [prev, setPrev] = useState(deps);
  if (prev.length !== deps.length || deps.some((d, i) => !Object.is(d, prev[i]))) {
    setPrev(deps);
    onChange();
  }
}
