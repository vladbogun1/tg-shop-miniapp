"use client";

/**
 * Фото черновиков отзывов: выбрали — сразу уменьшаем и загружаем, до отправки можно убрать или повторить. К отзыву их
 * прикрепляет отправка (`ids`); брошенные загрузки сервер удаляет сам.
 */
import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError } from "@shop/core/errors";
import type { ReviewApi } from "./api";
import { allReady, patchDraft, readyIds, roomFor, type DraftPhoto, type DraftPhotoPatch } from "./draft-photos";

let nextId = 0;

export interface PhotoDraftsOptions {
  api: Pick<ReviewApi, "uploadPhoto">;
  failedText: string;
}

export interface ReviewPhotosOptions extends PhotoDraftsOptions {
  /** Сколько фото у отзыва уже есть (правка, «добавить фото»). */
  taken?: number;
}

/** Фото нескольких отзывов на одном экране: загрузка идёт дальше, даже когда открыт другой товар. */
export interface PhotoDrafts {
  of: (owner: string, taken?: number) => ReviewPhotosState;
}

export interface ReviewPhotosState {
  items: DraftPhoto[];
  /** Сколько ещё можно добавить. */
  room: number;
  ids: number[];
  /** Все выбранные загружены — можно отправлять. */
  ready: boolean;
  err: string | null;
  add: (files: File[]) => void;
  remove: (id: string) => void;
  retry: (id: string) => void;
  /** Забыть выбранное: фото уже ушли в отзыв. */
  clear: () => void;
}

/** Фото одного отзыва. */
export function useReviewPhotos({ taken, ...options }: ReviewPhotosOptions): ReviewPhotosState {
  return usePhotoDrafts(options).of("", taken);
}

export function usePhotoDrafts({ api, failedText }: PhotoDraftsOptions): PhotoDrafts {
  const [items, setItems] = useState<DraftPhoto[]>([]);
  const [err, setErr] = useState<{ owner: string; text: string } | null>(null);
  const urls = useRef(new Map<string, string>());
  const alive = useRef(true);
  /** Что сейчас на экране: убранное, пока сжималось или грузилось, дальше не идёт. */
  const wanted = useRef(new Set<string>());

  useEffect(() => {
    const created = urls.current;
    alive.current = true;
    return () => {
      alive.current = false;
      created.forEach((u) => URL.revokeObjectURL(u));
      created.clear();
    };
  }, []);

  const patch = useCallback((id: string, p: DraftPhotoPatch) => {
    if (alive.current) setItems((list) => patchDraft(list, id, p));
  }, []);

  async function upload(owner: string, id: string, file: File) {
    try {
      const photo = await api.uploadPhoto(file, (sent) => patch(id, { progress: sent }));
      patch(id, { status: "ready", progress: 1, photo });
    } catch (e) {
      patch(id, { status: "failed" });
      if (alive.current && wanted.current.has(id)) setErr({ owner, text: e instanceof ApiError ? e.message : failedText });
    }
  }

  async function start(owner: string, id: string, original: File) {
    // Уменьшение снимка нужно только тем, кто выбрал фото; не загрузилось — отправляем оригинал.
    const { file, viewable } = await import("./photo-file").then((m) => m.preparePhoto(original)).catch(() => ({ file: original, viewable: true }));
    if (!alive.current || !wanted.current.has(id)) return;
    const preview = viewable ? URL.createObjectURL(file) : null;
    if (preview) urls.current.set(id, preview);
    patch(id, { file, preview });
    await upload(owner, id, file);
  }

  function add(owner: string, room: number, files: File[]) {
    setErr(null);
    const fresh = files.slice(0, room).map<DraftPhoto>((file) => ({
      id: `p${++nextId}`,
      owner,
      file,
      preview: null,
      status: "uploading",
      progress: 0,
      photo: null,
    }));
    setItems((list) => [...list, ...fresh]);
    for (const p of fresh) {
      wanted.current.add(p.id);
      void start(owner, p.id, p.file);
    }
  }

  function remove(id: string) {
    const url = urls.current.get(id);
    if (url) URL.revokeObjectURL(url);
    urls.current.delete(id);
    wanted.current.delete(id);
    setErr(null);
    setItems((list) => list.filter((p) => p.id !== id));
  }

  function retry(id: string) {
    const item = items.find((p) => p.id === id);
    if (!item) return;
    setErr(null);
    patch(id, { status: "uploading", progress: 0 });
    void upload(item.owner ?? "", id, item.file);
  }

  function of(owner: string, taken = 0): ReviewPhotosState {
    const own = items.filter((p) => p.owner === owner);
    const room = roomFor(own, taken);
    return {
      items: own,
      room,
      ids: readyIds(own),
      ready: allReady(own),
      err: err?.owner === owner ? err.text : null,
      add: (files) => add(owner, room, files),
      remove,
      retry,
      clear: () => own.forEach((p) => remove(p.id)),
    };
  }

  return { of };
}
