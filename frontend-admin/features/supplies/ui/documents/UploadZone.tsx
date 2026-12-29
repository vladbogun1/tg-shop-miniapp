"use client";

import { ImagePlus, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { cn } from "@/lib/cn";
import { MAX_PICTURES, percent, percentOf } from "../../model/files-limit";
import type { SupplyFile } from "../../model/types";
import { useWaitingPicture } from "../../queries/supplies";
import { ACCEPT, type PendingUpload, type Uploads } from "../../queries/uploads";

/** Выбор скринов: нажать, перетащить или вставить из буфера. Порядок скринов не важен — его поймёт чтение. */
export function UploadZone({ uploads }: { uploads: Uploads }) {
  const { files, pending, add, remove, dismiss } = uploads;
  const input = useRef<HTMLInputElement>(null);
  const [over, setOver] = useState(false);

  useEffect(() => {
    const paste = (e: ClipboardEvent) => {
      const pasted = Array.from(e.clipboardData?.files ?? []);
      if (pasted.length > 0) add(pasted);
    };
    window.addEventListener("paste", paste);
    return () => window.removeEventListener("paste", paste);
  }, [add]);

  return (
    <div className="flex flex-col gap-3">
      <input
        ref={input}
        type="file"
        multiple
        accept={ACCEPT}
        className="sr-only"
        tabIndex={-1}
        aria-hidden
        onChange={(e) => {
          add(Array.from(e.target.files ?? []));
          // Иначе тот же файл второй раз не выбрать.
          e.target.value = "";
        }}
      />
      <button
        type="button"
        onClick={() => input.current?.click()}
        onDragOver={(e) => {
          e.preventDefault();
          setOver(true);
        }}
        onDragLeave={() => setOver(false)}
        onDrop={(e) => {
          e.preventDefault();
          setOver(false);
          add(Array.from(e.dataTransfer.files));
        }}
        className={cn(
          "focusable flex min-h-[150px] w-full flex-col items-center justify-center gap-2 rounded-[var(--r-lg)] border border-dashed border-[var(--line-strong)] bg-[var(--surface-2)] p-5 text-center hover:border-[var(--accent)]",
          over && "border-[var(--accent)] bg-[var(--accent-soft)]",
        )}
      >
        <ImagePlus className="h-7 w-7 text-[var(--accent)]" aria-hidden />
        <b className="text-[16px]">Выберите скрины заказа</b>
        <span className="text-[13px] text-[var(--text-muted)]">Скрины из приложения, фото накладной, таблица или PDF. До {MAX_PICTURES} картинок</span>
      </button>
      {(files.length > 0 || pending.length > 0) && (
        <ul className="grid grid-cols-3 gap-2 sm:grid-cols-4 md:grid-cols-5">
          {files.map((f) => (
            <Loaded key={f.id} file={f} onRemove={() => void remove(f)} />
          ))}
          {pending.map((p) => (
            <Loading key={p.key} upload={p} onDismiss={() => dismiss(p.key)} />
          ))}
        </ul>
      )}
    </div>
  );
}

const TILE = "relative aspect-[3/4] overflow-hidden rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)]";

function Remove({ label, onClick }: { label: string; onClick: () => void }) {
  return (
    <button type="button" aria-label={label} onClick={onClick} className="focusable absolute right-0 top-0 grid h-11 w-11 place-items-start justify-items-end p-1.5">
      <span className="grid h-7 w-7 place-items-center rounded-full bg-black/70 text-white">
        <X className="h-4 w-4" aria-hidden />
      </span>
    </button>
  );
}

function Loaded({ file, onRemove }: { file: SupplyFile; onRemove: () => void }) {
  const url = useWaitingPicture(file.id);
  return (
    <li className={TILE}>
      {url ? <img src={url} alt={file.name} className="h-full w-full object-cover object-top" /> : <span className="shimmer block h-full w-full" />}
      <Remove label={file.page === null ? `Убрать ${file.name}` : `Убрать весь файл ${file.name}`} onClick={onRemove} />
    </li>
  );
}

function Loading({ upload, onDismiss }: { upload: PendingUpload; onDismiss: () => void }) {
  return (
    <li className={cn(TILE, "flex flex-col justify-end gap-1.5 p-2 text-[12px]", upload.failed && "border-[var(--danger)]")}>
      <span className="break-words">{upload.failed ?? upload.name}</span>
      {upload.failed ? (
        <Remove label="Убрать" onClick={onDismiss} />
      ) : (
        <>
          <span className="tabular text-[var(--text-muted)]">{percent(upload.sent)}</span>
          <span className="h-1 overflow-hidden rounded-full bg-[var(--surface-3)]">
            <span className="block h-full origin-left bg-[var(--accent)] transition-transform" style={{ transform: `scaleX(${percentOf(upload.sent)}%)` }} />
          </span>
        </>
      )}
    </li>
  );
}
