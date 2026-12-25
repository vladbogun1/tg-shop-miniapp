"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { tabFromSearch, tabSearch } from "../model/promo";
import type { PromoOrigin } from "../model/types";

/** Вкладка в адресе (`?tab=personal|review`), чтобы перезагрузка и ссылка её сохраняли. */
export function usePromoTab() {
  // Адрес — из маршрутизатора: при переходе внутри приложения window.location в момент рендера ещё старый.
  const search = useSearchParams().toString();
  const [tab, setTab] = useState<PromoOrigin>(() => tabFromSearch(search) ?? "OURS");
  useEffect(() => {
    window.history.replaceState(null, "", window.location.pathname + tabSearch(tab));
  }, [tab]);
  return { tab, setTab };
}
