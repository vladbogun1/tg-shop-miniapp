"use client";

import { useCallback, useEffect, useRef, useState } from "react";

export interface Attachment {
  file: File | null;
  /** `blob:` URL предпросмотра выбранного файла или `null`. */
  url: string | null;
  /** Выбрать файл (или `null` — убрать); прежний URL освобождается. */
  set: (file: File | null) => void;
}

/**
 * Файл + `blob:`-URL для предпросмотра. URL создаётся и освобождается в обработчике выбора (а не эффектом
 * «file → setPreview»), последний освобождается при размонтировании.
 */
export function useAttachment(): Attachment {
  const [state, setState] = useState<{ file: File; url: string } | null>(null);
  const live = useRef<string | null>(null);
  const set = useCallback((file: File | null) => {
    if (live.current) URL.revokeObjectURL(live.current);
    live.current = file ? URL.createObjectURL(file) : null;
    setState(file && live.current ? { file, url: live.current } : null);
  }, []);
  useEffect(
    () => () => {
      if (live.current) URL.revokeObjectURL(live.current);
      live.current = null;
    },
    []
  );
  return { file: state?.file ?? null, url: state?.url ?? null, set };
}
