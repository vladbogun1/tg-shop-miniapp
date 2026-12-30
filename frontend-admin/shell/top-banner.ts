/** Какая плашка стоит над страницей: чтобы они не складывались стопкой. */
export type TopBanner = "recap" | "whats-new" | "offers" | "none";

/**
 * «Обновить приложение» (его рисует `Shell` внизу экрана) важнее всего: пока оно висит, здесь пусто. Дальше —
 * непросмотренные «Итоги года», «Что нового», и только потом предложения (установить приложение, включить уведомления). Пока не известно,
 * есть ли новое, предложения ждут, чтобы не мигнуть; ошибка запроса их не держит.
 */
export function topBanner(s: {
  pathname: string;
  fullscreen: boolean;
  updateReady: boolean;
  loading: boolean;
  unseen: number;
  recap: boolean;
}): TopBanner {
  if (s.updateReady) return "none";
  if (s.recap && !s.fullscreen) return "recap";
  const news = s.unseen > 0 && !s.fullscreen && s.pathname !== "/whats-new";
  if (news) return "whats-new";
  return s.loading ? "none" : "offers";
}
