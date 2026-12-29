"use client";

import { ImagePlus, Plus, X } from "lucide-react";
import { useRef, useState } from "react";
import { Input } from "@/components/ui/Input";
import { productApi } from "@/features/product";
import { Image } from "@/lib/image";
import { errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { toast } from "@shop/ui/toast";
import { addPhoto, MAX_PHOTOS, photosOf, PHOTO_TYPES } from "../../model/card";
import type { SupplyNewCard } from "../../model/types";
import { Regenerate } from "./card-parts";

/** Фото новой карточки: найденные ИИ, свои с устройства или по ссылке. Нажатие на фото делает его обложкой. */
export function CardPhotos({ value, locked, onChange, card }: { value: string; locked: boolean; onChange(v: string): void; card: SupplyNewCard }) {
  const [link, setLink] = useState("");
  const [bad, setBad] = useState<string | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const own = useOwnPhotos(value, onChange);
  const list = photosOf(value);
  const still = locked || own.left > 0;
  const add = () => {
    const next = addPhoto(list, link);
    if (typeof next === "string") return setBad(next);
    onChange(next.join("\n"));
    setLink("");
    setBad(null);
  };
  return (
    <div className="flex flex-col gap-2">
      <span className="field-label">Фото · первое станет обложкой</span>
      <ul className="grid grid-cols-3 gap-2 sm:grid-cols-5">
        {list.map((src, i) => (
          <li key={src} className="relative">
            <button type="button" disabled={still || i === 0} aria-label={i === 0 ? "Обложка" : `Сделать фото ${i + 1} обложкой`} onClick={() => onChange([src, ...list.filter((x) => x !== src)].join("\n"))} className="focusable block w-full rounded-[var(--r-md)]">
              <Image src={src} alt="" size={300} className="aspect-square w-full rounded-[var(--r-md)] bg-white" />
            </button>
            {!still && (
              <button type="button" aria-label={`Убрать фото ${i + 1}`} onClick={() => onChange(list.filter((x) => x !== src).join("\n"))} className="focusable absolute right-0 top-0 grid h-11 w-11 place-items-start justify-items-end p-1.5">
                <span className="grid h-7 w-7 place-items-center rounded-full bg-black/70 text-white">
                  <X className="h-4 w-4" aria-hidden />
                </span>
              </button>
            )}
          </li>
        ))}
        {Array.from({ length: own.left }, (_, i) => (
          <li key={i} aria-hidden className="shimmer aspect-square rounded-[var(--r-md)] bg-[var(--surface-2)]" />
        ))}
      </ul>
      {list.length === 0 && own.left === 0 && <p className="text-[13px] text-[var(--text-muted)]">Фото пока нет.</p>}
      {!locked && list.length < MAX_PHOTOS && (
        <>
          <input ref={input} type="file" multiple accept={PHOTO_TYPES} className="sr-only" tabIndex={-1} aria-hidden onChange={(e) => {
              void own.upload(Array.from(e.target.files ?? []));
              // Иначе тот же файл второй раз не выбрать.
              e.target.value = "";
            }} />
          <Button icon={<ImagePlus className="h-4 w-4" />} loading={own.left > 0} onClick={() => input.current?.click()} className="w-full">
            {own.left > 0 ? "Загружаю фото" : "Загрузить с устройства"}
          </Button>
          <div className="flex items-start gap-2">
            <div className="min-w-0 flex-1">
              <Input value={link} onChange={(e) => setLink(e.target.value)} type="url" inputMode="url" placeholder="Ссылка на фото" aria-label="Ссылка на фото" error={bad ?? undefined} className="text-[16px]" />
            </div>
            <Button variant="ghost" icon={<Plus className="h-4 w-4" />} disabled={link.trim() === "" || still} onClick={add}>
              Добавить
            </Button>
          </div>
        </>
      )}
      {own.left === 0 && <Regenerate card={card} field="CARD_PHOTOS" label="Найти другие фото" onBack={onChange} />}
    </div>
  );
}

/** Список на время загрузки заперт, поэтому загруженное дописывается к тому, что было при выборе. */
function useOwnPhotos(value: string, onChange: (v: string) => void) {
  const [left, setLeft] = useState(0);
  const upload = async (picked: File[]) => {
    const list = photosOf(value);
    const files = picked.slice(0, MAX_PHOTOS - list.length);
    if (files.length < picked.length) toast.info(`Не больше ${MAX_PHOTOS} фото, лишние не взяты`);
    setLeft(files.length);
    const added: string[] = [];
    for (const f of files) {
      try {
        added.push((await productApi.uploadPhoto(f)).key);
      } catch (err) {
        toast.error(`${f.name}: ${errorMessage(err, undefined, "не загрузилось")}`);
      }
      setLeft((n) => n - 1);
    }
    if (added.length > 0) onChange([...list, ...added].join("\n"));
  };
  return { left, upload };
}
