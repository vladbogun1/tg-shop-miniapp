"use client";

import { QUERY_PRESETS } from "@shop/core/query";
import { useQuery } from "@tanstack/react-query";
import { yearRecapApi } from "./api";
import { yearRecapKeys } from "./keys";

/** Год, итоги которого показываем: страницу готовят раз в год, вместе с ней меняется и это число. */
export const RECAP_YEAR = 2026;

/** Есть ли итоги для этого админа. Сбой = нет: кнопка просто не появится. */
export function useRecapAvailable(): boolean {
  const { data } = useQuery({
    queryKey: yearRecapKeys.status(RECAP_YEAR),
    queryFn: () => yearRecapApi.status(RECAP_YEAR),
    ...QUERY_PRESETS.static,
  });
  return data?.available ?? false;
}

/** Сама страница, около мегабайта: только когда её открыли; после закрытия в памяти не держим. */
export function useRecapPage() {
  return useQuery({
    queryKey: yearRecapKeys.page(RECAP_YEAR),
    queryFn: () => yearRecapApi.page(RECAP_YEAR),
    ...QUERY_PRESETS.static,
    refetchOnWindowFocus: false,
    gcTime: 0,
  });
}
