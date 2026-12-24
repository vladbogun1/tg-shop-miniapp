// Экраны маршрутов — в screen.ts (маршрут не тянет barrel); здесь только то, что нужно другим фичам.
export { AccountReviewsLink } from "./ui/AccountReviewsLink";
export { reviewKeys, reviewsApi } from "./api";
export { RatingBadge } from "./ui/Stars";
export { OrderReviewsCard, ProductReviews } from "./ui/lazy";
