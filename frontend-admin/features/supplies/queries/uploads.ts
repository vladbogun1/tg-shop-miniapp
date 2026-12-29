"use client";

/**
 * Скрины заказа до отправки в поставку: грузятся по одному (фото с телефона — несколько мегабайт), с настоящим ходом.
 * Загруженное лежит на сервере, поэтому после перезагрузки страницы возвращается.
 */
import { errorMessage } from "@shop/core/errors";
import { toast } from "@shop/ui/toast";
import { useCallback, useEffect, useRef, useState } from "react";
import { suppliesApi } from "../api";
import { admitFiles, admitMessages } from "../model/files-limit";
import type { SupplyFile } from "../model/types";

export interface PendingUpload {
  key: number;
  name: string;
  /** Доля отправленного, 0…1. */
  sent: number;
  failed: string | null;
}

export const ACCEPT = "image/jpeg,image/png,image/webp,application/pdf";

let seq = 0;

/** `restore` — вернуть загруженное раньше: только при создании поставки, иначе чужие скрины попали бы в этот заказ. */
export function useUploads(restore: boolean) {
  const [files, setFiles] = useState<SupplyFile[]>([]);
  const [pending, setPending] = useState<PendingUpload[]>([]);
  const queue = useRef<{ key: number; file: File }[]>([]);
  const busy = useRef(false);
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  useEffect(() => {
    if (!restore) return;
    suppliesApi
      .waitingFiles()
      .then((list) => alive.current && setFiles((now) => (now.length > 0 ? now : list)))
      // Не вернулись прошлые скрины — их добавят заново, экран работает и без них.
      .catch(() => undefined);
  }, [restore]);

  const patch = useCallback((key: number, change: Partial<PendingUpload>) => {
    if (alive.current) setPending((all) => all.map((p) => (p.key === key ? { ...p, ...change } : p)));
  }, []);

  const pump = useCallback(async () => {
    if (busy.current) return;
    busy.current = true;
    for (let next = queue.current.shift(); next && alive.current; next = queue.current.shift()) {
      const { key, file } = next;
      try {
        const saved = await suppliesApi.upload(file, (sent) => patch(key, { sent }));
        if (!alive.current) break;
        setFiles((now) => [...now, ...saved.filter((s) => !now.some((f) => f.id === s.id))]);
        setPending((all) => all.filter((p) => p.key !== key));
      } catch (e) {
        patch(key, { failed: errorMessage(e, undefined, "Файл не загрузился") });
      }
    }
    busy.current = false;
  }, [patch]);

  const add = useCallback(
    (picked: readonly File[]) => {
      const taken = files.length + queue.current.length + (busy.current ? 1 : 0);
      const admitted = admitFiles(picked, taken);
      for (const text of admitMessages(admitted, taken)) toast.info(text);
      if (admitted.take.length === 0) return;
      const items = admitted.take.map((file) => ({ key: ++seq, file }));
      queue.current.push(...items);
      setPending((all) => [...all, ...items.map((i) => ({ key: i.key, name: i.file.name || "Скрин", sent: 0, failed: null }))]);
      void pump();
    },
    [files.length, pump],
  );

  const remove = useCallback(async (file: SupplyFile) => {
    try {
      await suppliesApi.removeFile(file.id);
      // Страница PDF удаляется вместе со всем PDF.
      setFiles((now) => now.filter((f) => f.id !== file.id && (file.page === null || f.uploadId !== file.uploadId)));
    } catch (e) {
      toast.error(errorMessage(e, undefined, "Не удалось убрать скрин"));
    }
  }, []);

  /** Удалить всё загруженное, не дожидаясь: экран уже уходит. */
  const discard = useCallback(() => {
    const one = new Map(files.map((f) => [f.page === null ? `f${f.id}` : `u${f.uploadId}`, f.id]));
    for (const id of one.values()) suppliesApi.removeFile(id).catch(() => undefined);
  }, [files]);

  const dismiss = useCallback((key: number) => setPending((all) => all.filter((p) => p.key !== key)), []);
  return { files, pending, uploading: pending.some((p) => p.failed === null), add, remove, discard, dismiss };
}

export type Uploads = ReturnType<typeof useUploads>;
