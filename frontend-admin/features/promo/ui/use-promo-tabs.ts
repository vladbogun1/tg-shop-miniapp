"use client";

import { useEffect, useState } from "react";
import { tabFromSearch, tabSearch } from "../model/promo";
import type { PromoOrigin } from "../model/types";

/** Вкладка в адресе (`?tab=personal|review`), чтобы перезагрузка и ссылка её сохраняли. */
export function usePromoTab() {
  // Экран монтируется после гидрации (AuthGate): вкладку из адреса читаем сразу.
  const [tab, setTab] = useState<PromoOrigin>(() => tabFromSearch(window.location.search) ?? "OURS");
  useEffect(() => {
    window.history.replaceState(null, "", window.location.pathname + tabSearch(tab));
  }, [tab]);
  return { tab, setTab };
}
