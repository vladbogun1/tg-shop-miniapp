"use client";

/**
 * Работа с фото отзыва грузится отдельным куском, когда форма уже на экране: карточка товара и заказ тянут отзывы
 * в стартовый бандл, а фото добавляют единицы.
 */
import { type ComponentProps, lazy, Suspense } from "react";
import { lazyChunkStub } from "@shop/ui/chunk-stub";

const Field = lazy(() => lazyChunkStub(import("./ReviewPhotoField").then((m) => ({ default: m.ReviewPhotoField }))));
const Add = lazy(() => lazyChunkStub(import("./AddPhotos").then((m) => ({ default: m.AddPhotos }))));

/** Место под поле до загрузки — чтобы кнопка «Отправить» не прыгнула под пальцем. */
const Placeholder = () => <div aria-hidden className="min-h-[76px]" />;

export function ReviewPhotoField(props: ComponentProps<typeof Field>) {
  return (
    <Suspense fallback={<Placeholder />}>
      <Field {...props} />
    </Suspense>
  );
}

export function AddPhotos(props: ComponentProps<typeof Add>) {
  if (!props.review.canAddPhotos) return null;
  return (
    <Suspense fallback={<Placeholder />}>
      <Add {...props} />
    </Suspense>
  );
}
