/** Какая плашка стоит над страницей: чтобы они не складывались стопкой. */
export type TopBanner = "whats-new" | "offers" | "none";

/**
 * «Обновить приложение» (его рисует `Shell` внизу экрана) важнее всего: пока оно висит, здесь пусто. Дальше —
 * «Что нового», и только потом предложения (установить приложение, включить уведомления). Пока не известно,
 * есть ли новое, предложения ждут, чтобы не мигнуть; ошибка запроса их не держит.
 */
export function topBanner(s: {
  pathname: string;
  fullscreen: boolean;
  updateReady: boolean;
  loading: boolean;
  unseen: number;
}): TopBanner {
  if (s.updateReady) return "none";
  const news = s.unseen > 0 && !s.fullscreen && s.pathname !== "/whats-new";
  if (news) return "whats-new";
  return s.loading ? "none" : "offers";
}
