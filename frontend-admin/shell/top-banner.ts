/** Какая плашка стоит над страницей: чтобы они не складывались стопкой. */
export type TopBanner = "whats-new" | "offers" | "none";

/**
 * «Обновить приложение» важнее всего: пока открыта старая админка, рассказывать о новом рано. Дальше —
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
  const news = s.unseen > 0 && !s.updateReady && !s.fullscreen && s.pathname !== "/whats-new";
  if (news) return "whats-new";
  return s.loading ? "none" : "offers";
}
