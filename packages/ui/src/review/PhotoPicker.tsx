"use client";

import { Camera, ImageIcon, RotateCcw, X } from "lucide-react";
import { useRef, type ChangeEvent } from "react";
import { toPercent } from "@shop/core/percent";

export interface PhotoPickerItem {
  id: string;
  /** Что показать в миниатюре; null — показать нечего, стоит значок. */
  preview: string | null;
  status: "uploading" | "ready" | "failed";
  /** 0…1 */
  progress: number;
}

export interface PhotoPickerTexts {
  add: string;
  hint: string;
  remove: string;
  retry: string;
  uploading: string;
}

const TILE = "relative h-[76px] w-[76px] shrink-0 rounded-[var(--r)] border";

function Tile({ item, disabled, texts, onRemove, onRetry }: { item: PhotoPickerItem; disabled?: boolean; texts: PhotoPickerTexts; onRemove: () => void; onRetry: () => void }) {
  const failed = item.status === "failed";
  return (
    <li className={`${TILE} bg-[var(--surface-2)] ${failed ? "border-[var(--danger)]" : "border-[var(--line)]"}`}>
      <span className="flex h-full w-full items-center justify-center overflow-hidden rounded-[inherit]">
        {item.preview ? (
          // eslint-disable-next-line @next/next/no-img-element -- blob: снимка с телефона, оптимизировать нечего
          <img src={item.preview} alt="" className={`h-full w-full object-cover ${item.status === "ready" ? "" : "opacity-50"}`} />
        ) : (
          <ImageIcon className="h-6 w-6 text-[var(--faint)]" strokeWidth={2} aria-hidden />
        )}
      </span>
      {item.status === "uploading" && (
        <span role="progressbar" aria-label={texts.uploading} aria-valuenow={Math.round(toPercent(item.progress))} className="absolute inset-x-2 bottom-2 h-1 overflow-hidden rounded-full bg-black/60">
          <span className="block h-full rounded-full bg-[var(--accent)] transition-[width] duration-200" style={{ width: `${Math.max(6, toPercent(item.progress))}%` }} />
        </span>
      )}
      {failed && (
        <button type="button" disabled={disabled} onClick={onRetry} aria-label={texts.retry} title={texts.retry} className="tap absolute inset-0 grid place-items-center rounded-[inherit] bg-black/45 text-white">
          <RotateCcw className="h-5 w-5" strokeWidth={2.5} aria-hidden />
        </button>
      )}
      {/* Кружок маленький, нажимается вся зона 40×40 в углу. Во время отправки не работает: фото уже уходит в отзыв. */}
      <button type="button" disabled={disabled} onClick={onRemove} aria-label={texts.remove} className="tap disabled:opacity-40 absolute -right-3 -top-3 grid h-10 w-10 place-items-center">
        <span className="grid h-6 w-6 place-items-center rounded-full border border-[var(--line-strong)] bg-[var(--surface-3)] text-[var(--ink)]">
          <X className="h-3.5 w-3.5" strokeWidth={2.75} aria-hidden />
        </span>
      </button>
    </li>
  );
}

/** Миниатюры выбранных фото и плитка «Добавить фото». На телефоне система сама предложит камеру или галерею. */
export function PhotoPicker({
  items,
  room,
  disabled,
  texts,
  onAdd,
  onRemove,
  onRetry,
}: {
  items: PhotoPickerItem[];
  room: number;
  disabled?: boolean;
  texts: PhotoPickerTexts;
  onAdd: (files: File[]) => void;
  onRemove: (id: string) => void;
  onRetry: (id: string) => void;
}) {
  const input = useRef<HTMLInputElement>(null);

  function pick(e: ChangeEvent<HTMLInputElement>) {
    const files = Array.from(e.target.files ?? []);
    // Иначе тот же файл, выбранный снова после «убрать», не вызовет change.
    e.target.value = "";
    if (files.length > 0) onAdd(files);
  }

  return (
    <div>
      <input ref={input} type="file" hidden multiple={room > 1} accept="image/*" onChange={pick} />
      <div className="flex flex-wrap items-center gap-3">
        {items.length > 0 && (
          <ul className="contents">
            {items.map((p) => (
              <Tile key={p.id} item={p} disabled={disabled} texts={texts} onRemove={() => onRemove(p.id)} onRetry={() => onRetry(p.id)} />
            ))}
          </ul>
        )}
        {room > 0 && (
          <button
            type="button"
            disabled={disabled}
            onClick={() => input.current?.click()}
            className={
              items.length > 0
                ? `${TILE} tap grid place-items-center border-dashed border-[var(--line-strong)] text-[var(--muted)] hover:border-[var(--accent)] hover:text-[var(--accent-hi)] disabled:opacity-60`
                : "tap flex min-h-12 w-full items-center gap-3 rounded-[var(--r)] border border-dashed border-[var(--line-strong)] px-3 py-2.5 text-left hover:border-[var(--accent)] disabled:opacity-60"
            }
            aria-label={items.length > 0 ? texts.add : undefined}
          >
            <Camera className="h-5 w-5 shrink-0 text-[var(--accent)]" strokeWidth={2.25} aria-hidden />
            {items.length === 0 && (
              <span className="min-w-0">
                <span className="block text-[13px] font-semibold text-[var(--ink)]">{texts.add}</span>
                <span className="block text-[12px] leading-snug text-[var(--muted)]">{texts.hint}</span>
              </span>
            )}
          </button>
        )}
      </div>
    </div>
  );
}
