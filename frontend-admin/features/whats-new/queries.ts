"use client";

import { QUERY_PRESETS } from "@shop/core/query";
import { useApiMutation } from "@shop/ui/mutation";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { whatsNewApi } from "./api";
import { whatsNewKeys } from "./keys";

export function useReleaseNotes(limit: number) {
  return useQuery({
    queryKey: whatsNewKeys.list(limit),
    queryFn: () => whatsNewApi.list(limit),
    placeholderData: keepPreviousData,
    // Ушли со страницы — список забыт: из кэша он вернулся бы со старыми пометками «новое».
    gcTime: 0,
  });
}

/** Для плашки. Опроса нет: релизы редки, хватает проверки при возврате в окно (не чаще раза в 5 минут). */
export function useUnseenReleases() {
  return useQuery({
    queryKey: whatsNewKeys.unseen(),
    queryFn: whatsNewApi.unseen,
    ...QUERY_PRESETS.static,
    refetchOnWindowFocus: true,
  });
}

/**
 * «Прочитано» до записи `lastId`. Список нарочно не перезапрашивается: иначе пометка «новое» исчезла бы
 * у человека на глазах. Сбой молчит: плашка просто покажется ещё раз.
 */
export function useMarkReleasesSeen() {
  return useApiMutation<void, number>({
    mutationFn: whatsNewApi.seen,
    optimistic: { key: whatsNewKeys.unseen(), apply: (old) => ({ ...(old as object), count: 0, title: null }) },
    invalidate: [whatsNewKeys.unseen()],
    toastOnError: false,
  });
}
