"use client";

/**
 * Отзывы на товары заказа одной формой: купон, лента товаров, открытый товар и одна отправка на всё готовое.
 * Купон меняется сразу, пока форма заполняется.
 */
import { Check } from "lucide-react";
import { useEffect, useId, useRef } from "react";
import type { OrderReviewLine, OrderReviews } from "@shop/core/types";
import { PhotoStrip } from "@shop/ui/review";
import { DeckActions } from "./DeckActions";
import type { DeckKit } from "./deck-kit";
import { previewBonus, type DraftOf, type LineDraft } from "./order-draft";
import { offerAmount, OrderReviewCoupon } from "./OrderReviewCoupon";
import { ReviewPhotoField } from "./photos";
import { photoStripTexts } from "./texts";
import { useOrderDeck, type OrderDeck } from "./use-order-deck";

/** Лента товаров: зелёная галочка — отзыв отправлен, оранжевая — готов к отправке. */
function Thumbs({ order, deck, kit }: { order: OrderReviews; deck: OrderDeck; kit: DeckKit }) {
  return (
    <ul className="no-scrollbar -mx-1 flex gap-3 overflow-x-auto px-1 py-2">
      {order.lines.map((l) => {
        const filled = deck.ready.includes(l);
        const selected = l === deck.line;
        return (
          <li key={l.orderItemId} className="shrink-0">
            <button
              type="button"
              aria-label={l.title}
              aria-current={selected}
              onClick={() => {
                kit.tap?.();
                deck.open(l.orderItemId);
              }}
              className={`tap relative block h-14 w-14 rounded-[var(--r)] border-2 bg-[var(--surface-2)] ${selected ? "border-[var(--accent)]" : "border-[var(--line)]"}`}
            >
              <span className="block h-full w-full overflow-hidden rounded-[4px]">{kit.image(l.imageUrl, "")}</span>
              {(filled || l.review) && (
                <span className={`absolute -right-1.5 -top-1.5 grid h-5 w-5 place-items-center rounded-full text-[#0E0E10] ${l.review && !filled ? "bg-[var(--ok)]" : "bg-[var(--accent)]"}`}>
                  <Check className="h-3 w-3" strokeWidth={3.5} aria-hidden />
                </span>
              )}
            </button>
          </li>
        );
      })}
    </ul>
  );
}

function WriteFields({ draft, deck, kit }: { draft: LineDraft; deck: OrderDeck; kit: DeckKit }) {
  const { t, maxLength } = kit;
  const id = useId();
  return (
    <>
      <div>
        <p id={`${id}-stars`} className="sr-only">
          {t("reviews.deck.rating")}
        </p>
        {kit.stars({ value: draft.rating, onChange: (rating) => deck.write({ rating }), labelId: `${id}-stars`, disabled: deck.busy })}
      </div>
      <textarea
        value={draft.text}
        onChange={(e) => deck.write({ text: e.target.value.slice(0, maxLength) })}
        aria-label={t("reviews.deck.text")}
        placeholder={t("reviews.form.placeholder")}
        rows={3}
        maxLength={maxLength}
        disabled={deck.busy}
        className="w-full resize-y rounded-[var(--r)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-3 py-2.5 text-[16px] leading-snug text-[var(--ink)] outline-none placeholder:text-[var(--faint)] focus:border-[var(--accent)] focus:shadow-[0_0_0_3px_var(--accent-soft)]"
      />
    </>
  );
}

/** Отзыв о товаре, который уже отправлен. */
function Written({ line, kit }: { line: OrderReviewLine; kit: DeckKit }) {
  const review = line.review!;
  return (
    <div>
      <p className="flex items-center gap-1.5 text-[13px] font-semibold text-[var(--ok)]">
        <Check className="h-4 w-4" strokeWidth={2.75} aria-hidden />
        {kit.t("reviews.deck.done")}
      </p>
      <p className="mt-1.5 line-clamp-4 whitespace-pre-line break-words text-[14px] leading-relaxed text-[var(--muted)]">{review.text}</p>
      <PhotoStrip photos={review.photos} src={kit.photoSrc} texts={photoStripTexts(kit.t)} className="mt-3" />
    </div>
  );
}

/** Что даст фото к открытому товару; пусто, когда скидка от него не вырастет. */
function photoGain(order: OrderReviews, line: OrderReviewLine, draftOf: DraftOf, kit: DeckKit): string | null {
  if (draftOf(line).photos.length > 0 || line.review?.photos.length) return null;
  const now = previewBonus(order, draftOf);
  const withPhoto = previewBonus(order, (l) => (l === line ? { ...draftOf(l), photos: [PROBE] } : draftOf(l)));
  if (!now || !withPhoto?.offer || withPhoto.expected <= now.expected) return null;
  return kit.t("reviews.deck.gain", { d: offerAmount(withPhoto.offer, kit.t, kit.money) });
}
const NOTHING: LineDraft = { rating: 0, text: "", photos: [] };
const PROBE = { id: "probe", status: "uploading" } as LineDraft["photos"][number];

export function OrderReviewDeck({ order, kit, onChanged }: { order: OrderReviews; kit: DeckKit; onChanged: (order: OrderReviews) => void }) {
  const { t } = kit;
  const deck = useOrderDeck({
    api: kit.api,
    order,
    messages: { failed: t("reviews.form.failed"), photoFailed: t("reviews.photos.failed") },
    onChanged,
    onSent: kit.success,
  });
  const { line, sent } = deck;
  const top = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (sent && top.current && top.current.getBoundingClientRect().top < 0) top.current.scrollIntoView({ behavior: "smooth", block: "start" });
  }, [sent]);
  const draft = deck.draftOf(line);
  const preview = previewBonus(order, deck.draftOf);
  // Перед «Отправить без него» обещаем только то, что даст готовое, а не всё начатое.
  const willGet = deck.confirming ? previewBonus(order, (l) => (deck.ready.includes(l) ? deck.draftOf(l) : NOTHING)) : preview;
  const gain = photoGain(order, line, deck.draftOf, kit);
  const canAddPhotos = !line.review || line.review.canAddPhotos;
  return (
    <div ref={top} className={`flex scroll-mt-[calc(var(--header-h,72px)+32px)] flex-col gap-4 ${kit.wide ? "lg:grid lg:grid-cols-[340px_minmax(0,1fr)] lg:items-start lg:gap-7" : ""}`}>
      <div className={kit.wide ? "lg:sticky lg:top-[calc(var(--header-h)+16px)]" : undefined}>
        <OrderReviewCoupon order={order} preview={willGet} kit={kit} />
      </div>
      <div className="flex min-w-0 flex-col gap-3">
        {deck.sent && (
          <p role="status" className="text-[14px] font-semibold text-[var(--ok)]">
            {t(order.lines.some((l) => l.review?.status === "PENDING") ? "reviews.deck.thanksModeration" : "reviews.deck.thanks")}
          </p>
        )}
        {order.lines.length > 1 && <Thumbs order={order} deck={deck} kit={kit} />}
        <div className="flex items-center gap-3">
          {order.lines.length === 1 && (
            <span className="h-14 w-14 shrink-0 overflow-hidden rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)]">{kit.image(line.imageUrl, "")}</span>
          )}
          <div className="min-w-0">
            <p className="line-clamp-2 text-[15px] font-semibold leading-snug text-[var(--ink)]">{line.title}</p>
            {line.variantName && <p className="text-[13px] text-[var(--muted)]">{line.variantName}</p>}
          </div>
        </div>
        {line.review ? <Written line={line} kit={kit} /> : <WriteFields key={line.orderItemId} draft={draft} deck={deck} kit={kit} />}
        {canAddPhotos && (
          <div>
            {gain && <p className="text-[13px] font-semibold text-[var(--accent-hi)]">{gain}</p>}
            <ReviewPhotoField photos={deck.photosOf(line)} disabled={deck.busy} t={t} />
          </div>
        )}
        {deck.err && (
          <p role="alert" className="text-[13px] font-semibold text-[var(--danger)]">
            {deck.err}
          </p>
        )}
        <DeckActions order={order} deck={deck} willGet={willGet} kit={kit} />
      </div>
    </div>
  );
}
