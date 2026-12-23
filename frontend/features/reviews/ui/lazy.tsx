"use client";

/**
 * Отзывы внутри чужих экранов (товар, заказ) стоят ниже первого экрана, поэтому грузятся отдельными кусками:
 * витрина и заказ не тянут форму и список отзывов в стартовый бандл. Разделы кабинета всё равно ждут данные.
 */
import dynamic from "next/dynamic";

const Loading = () => <div aria-hidden className="shimmer mt-6 h-[200px] rounded-[var(--r-card)]" />;

export const ProductReviews = dynamic(() => import("./ProductReviews").then((m) => m.ProductReviews), { loading: Loading });
export const OrderDeck = dynamic(() => import("./OrderDeck").then((m) => m.OrderDeck), { loading: Loading });
export const ReviewsSections = dynamic(() => import("./ReviewsSections").then((m) => m.ReviewsSections), { loading: Loading });
