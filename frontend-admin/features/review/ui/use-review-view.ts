"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useMemo, useRef, useState } from "react";
import { useOnDepsChange } from "@shop/ui/use-on-change";
import { useDebounced } from "@/lib/use-debounced";
import { pageAfterEmptied, parseRatings, parseReviewFilter, reviewsSearch } from "../model/filters";
import { pickAfterRemoval } from "../model/moderation";
import type { AdminReviewPage, ReviewFilter } from "../model/types";

/**
 * Фильтр экрана (статус, товар, поиск, оценки, «Без ответа», «С фото», страница), синхронный с URL: читается один раз при
 * открытии (через useSearchParams) и пишется обратно через replaceState, чтобы перезагрузка
 * и ссылка сохраняли фильтр. Поиск уходит на сервер с задержкой (`q`), а в поле (`search`) обновляется сразу.
 * Любое изменение фильтра возвращает на первую страницу.
 */
function readUrlFilter(sp: URLSearchParams) {
  return {
    status: parseReviewFilter(sp.get("status")) ?? ("PENDING" as ReviewFilter),
    productId: sp.get("productId") || null,
    search: sp.get("q") ?? "",
    ratings: parseRatings(sp.get("ratings")),
    unanswered: sp.get("unanswered") === "1",
    withPhotos: sp.get("photos") === "1",
  };
}

export function useReviewFilterState() {
  // Адрес — из маршрутизатора (при переходе внутри приложения window.location в момент рендера ещё старый).
  const params = useSearchParams();
  const [url] = useState(() => readUrlFilter(params));
  const [status, setStatus] = useState<ReviewFilter>(url.status);
  const [productId, setProductId] = useState<string | null>(url.productId);
  const [search, setSearch] = useState(url.search);
  const [ratings, setRatings] = useState<number[]>(url.ratings);
  const [unanswered, setUnanswered] = useState(url.unanswered);
  const [withPhotos, setWithPhotos] = useState(url.withPhotos);
  const [page, setPage] = useState(0);
  const q = useDebounced(search.trim());
  const ratingsKey = ratings.join(",");

  useEffect(() => {
    window.history.replaceState(null, "", window.location.pathname + reviewsSearch(status, productId, { q, ratings, unanswered, withPhotos }));
  }, [status, productId, q, ratings, unanswered, withPhotos]);

  // Новый поисковый запрос, оценки, «Без ответа» или «С фото» — страница с номером прошлой выдачи уже не имеет смысла.
  useOnDepsChange([q, ratingsKey, unanswered, withPhotos], () => setPage(0));

  return {
    status,
    setStatus,
    productId,
    setProductId,
    search,
    setSearch,
    q,
    ratings,
    setRatings,
    unanswered,
    setUnanswered,
    withPhotos,
    setWithPhotos,
    page,
    setPage,
  };
}

/**
 * Какой отзыв открыт. Выбранный пропал (опубликовали, скрыли, удалили) — открывается следующий за ним;
 * на ноутбуке всегда открыт какой-то отзыв, на телефоне — только по нажатию. Страница опустела — шаг назад.
 */
export function useReviewSelection(ids: number[], desktop: boolean, data: AdminReviewPage | undefined, page: number, setPage: (p: number) => void) {
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const prevIds = useRef<number[]>([]);
  // Срабатываем по составу списка, а не по новому массиву на каждый рендер.
  const idsKey = ids.join(",");
  const list = useMemo(() => (idsKey ? idsKey.split(",").map(Number) : []), [idsKey]);

  useEffect(() => {
    const back = pageAfterEmptied(data, page);
    if (back !== null) setPage(back);
  }, [data, page, setPage]);

  useEffect(() => {
    if (selectedId != null && !list.includes(selectedId)) setSelectedId(pickAfterRemoval(prevIds.current, list, selectedId));
    else if (selectedId == null && desktop && list.length > 0) setSelectedId(list[0]);
    prevIds.current = list;
  }, [list, selectedId, desktop]);

  return { selectedId, setSelectedId };
}
