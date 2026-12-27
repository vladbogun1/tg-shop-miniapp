/**
 * Переходы с рекламы — единственное место с путями `/api/public/ads`. Доступно и гостю: ключ перехода случайный,
 * его знает только этот браузер.
 */
import type { Schemas } from "@shop/core/api/schemas";
import type { HttpClient } from "@shop/core/http";

export interface AdOpened {
  /** null — не реклама или свой человек (админ): дальше сообщать нечего. */
  touchId: string | null;
  /** Сервер шлёт TikTok события этого перехода (если человек не отказался). */
  events: boolean;
  /** Что открывает ссылка: нужно Mini App, у которого в адресе только код. */
  target: Schemas["AdLinkDto"]["target"] | null;
  targetId: string | null;
}

export type AdOpen = Partial<Schemas["AdTouchOpen"]>;
export type AdUpdate = Partial<Schemas["AdTouchUpdate"]>;

export type AdChoice = Partial<Schemas["AdChoiceInput"]>;

export interface AdsApi {
  open(body: AdOpen): Promise<AdOpened>;
  update(touchId: string, body: AdUpdate): Promise<void>;
  /** Ответ про TikTok; без `refused` — только узнать нынешний. */
  choose(body: AdChoice): Promise<Schemas["AdChoiceDto"]>;
}

/**
 * `/choice` открыт всем: с истёкшим входом сайта он не даёт 401, а отвечает как гостю, и ответ не попадает в аккаунт.
 * Тогда обновляем вход и спрашиваем ещё раз.
 */
export function keepingAccount(api: AdsApi, signedIn: () => boolean, refresh: () => Promise<unknown>): AdsApi {
  return {
    ...api,
    async choose(body) {
      const first = await api.choose(body);
      if (first.account || !signedIn()) return first;
      await refresh();
      return api.choose(body);
    },
  };
}

export function createAdsApi(http: Pick<HttpClient, "post">, miniApp: boolean): AdsApi {
  return {
    open: (body) => http.post<AdOpened>(`/api/public/ads/touch${miniApp ? "?miniApp=true" : ""}`, body),
    update: (touchId, body) => http.post<void>(`/api/public/ads/touch/${touchId}`, body),
    choose: (body) => http.post<Schemas["AdChoiceDto"]>("/api/public/ads/choice", body),
  };
}
