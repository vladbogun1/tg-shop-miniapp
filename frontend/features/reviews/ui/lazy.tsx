"use client";

/**
 * Отзывы внутри чужих экранов (товар, заказ) стоят ниже первого экрана, поэтому грузятся отдельными кусками:
 * витрина и заказ не тянут форму и список отзывов в стартовый бандл. Разделы кабинета всё равно ждут данные.
 */
import dynamic from "next/dynamic";
import { withChunkStub } from "@shop/ui/chunk-stub";

const Loading = () => <div aria-hidden className="shimmer mt-6 h-[200px] rounded-[var(--r-card)]" />;

export const ProductReviews = dynamic(() => withChunkStub(import("./ProductReviews").then((m) => m.ProductReviews)), { loading: Loading });
/** Без заглушки: пока неизвестно, есть ли что оценивать, на месте карточки ничего нет. */
export const OrderReviewsCard = dynamic(() => withChunkStub(import("./OrderReviewsCard").then((m) => m.OrderReviewsCard)));
export const ReviewsSections = dynamic(() => withChunkStub(import("./ReviewsSections").then((m) => m.ReviewsSections)), { loading: Loading });
