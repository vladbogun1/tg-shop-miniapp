"use client";

import { CircleAlert, CloudOff, RotateCw } from "lucide-react";
import { useDesk } from "../../queries/desk";

/** Дошли ли правки. Когда всё сохранено, молчит. */
export function SaveIndicator() {
  const { save, retry } = useDesk();
  if (save === "saved") return null;
  if (save === "saving") {
    return (
      <span role="status" className="flex items-center gap-1.5 text-[12px] text-[var(--text-muted)]">
        <RotateCw className="h-3.5 w-3.5 animate-spin motion-reduce:animate-none" aria-hidden />
        Сохраняем
      </span>
    );
  }
  if (save === "stuck") {
    return (
      <span role="status" className="flex items-center gap-1.5 text-[12px] text-[var(--danger-ink)]">
        <CircleAlert className="h-3.5 w-3.5" aria-hidden />
        Правка не сохранилась
      </span>
    );
  }
  return (
    <button type="button" onClick={retry} className="focusable flex min-h-9 items-center gap-1.5 rounded-[var(--r-sm)] text-[12px] text-[var(--warn)] pointer-coarse:min-h-11">
      <CloudOff className="h-3.5 w-3.5" aria-hidden />
      Нет связи. Повторить
    </button>
  );
}
