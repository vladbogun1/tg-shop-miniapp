"use client";

/** Низ формы отзывов на заказ: какой станет скидка, чего не хватает открытому товару, «Дальше» и отправка всего готового. */
import type { OrderReviews } from "@shop/core/types";
import { Button } from "@shop/ui/primitives";
import type { DeckKit } from "./deck-kit";
import { isStarted, missingIn, type BonusPreview } from "./order-draft";
import { offerAmount } from "./OrderReviewCoupon";
import type { OrderDeck } from "./use-order-deck";
import { REVIEW_MIN_LENGTH } from "./use-review-form";

interface Props {
  deck: OrderDeck;
  kit: DeckKit;
}

/** На телефоне купон к этому месту уже прокручен вверх, поэтому цифра повторяется здесь; `always` — и на широком экране, когда она меньше, чем на купоне. */
function WillGet({ willGet, always, kit }: { willGet: BonusPreview | null; always: boolean; kit: DeckKit }) {
  if (willGet?.state !== "draft" || !willGet.offer) return null;
  return (
    <p className={`text-[14px] font-bold text-[var(--accent-hi)] ${kit.wide && !always ? "lg:hidden" : ""}`}>
      {kit.t("reviews.deck.willGet", { d: offerAmount(willGet.offer, kit.t, kit.money) })}
    </p>
  );
}

function MissingHint({ deck, kit }: Props) {
  const { line, next, confirming } = deck;
  const draft = deck.draftOf(line);
  // Нетронутый товар можно пропустить, поэтому подсказка нужна, только когда идти больше некуда.
  if (!isStarted(draft) && (next || line.review)) return null;
  const missing = missingIn(line, draft);
  if (!missing) return null;
  return (
    <p role={confirming ? "alert" : undefined} className={`text-[13px] font-medium ${confirming ? "text-[var(--warn)]" : "text-[var(--muted)]"}`}>
      {confirming && `${kit.t("reviews.deck.unfinished")} `}
      {kit.t(`reviews.deck.missing.${missing}`, { n: REVIEW_MIN_LENGTH })}
    </p>
  );
}

function sendLabel({ deck, kit }: Props): string {
  if (deck.confirming) return kit.t("reviews.deck.sendWithout");
  return deck.ready.length > 1 ? kit.t("reviews.deck.sendMany", { n: deck.ready.length }) : kit.t("reviews.form.submit");
}

export function DeckActions({ order, willGet, deck, kit }: Props & { order: OrderReviews; willGet: BonusPreview | null }) {
  const { line, next, ready, busy } = deck;
  const started = isStarted(deck.draftOf(line));
  if (order.lines.every((l) => l.review) && !started && ready.length === 0) return null;
  // Открытый товар готов, а другие ещё нет — главная кнопка ведёт дальше; иначе главная — отправка.
  const goOn = !!next && ready.includes(line) && !deck.confirming;
  return (
    <div className="flex flex-col gap-2.5">
      <WillGet willGet={willGet} always={deck.confirming} kit={kit} />
      <MissingHint deck={deck} kit={kit} />
      <div className="flex flex-wrap gap-2.5">
        {next && (
          <Button
            variant={goOn ? "accent" : "surface"}
            className="flex-1 basis-[140px]"
            disabled={busy}
            onClick={() => {
              kit.tap?.();
              deck.open(next.orderItemId);
            }}
          >
            {kit.t(started || line.review ? "reviews.deck.nextItem" : "reviews.deck.skip")}
          </Button>
        )}
        {(ready.length > 0 || !next) && (
          <Button variant={goOn ? "surface" : "accent"} className="flex-1 basis-[200px]" loading={busy} disabled={ready.length === 0} onClick={() => void deck.send()}>
            {sendLabel({ deck, kit })}
          </Button>
        )}
      </div>
    </div>
  );
}
