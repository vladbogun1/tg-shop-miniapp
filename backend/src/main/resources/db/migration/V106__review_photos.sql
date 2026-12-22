-- Фото покупателя к отзыву (22.12.2026). Файл лежит в products/reviews/{uuid}/photo.webp: уже пережатый, без EXIF.
-- Строка появляется при загрузке, ещё до отзыва: review_id NULL = фото ни к чему не прикреплено, такие строки вместе
-- с файлами раз в час убирает ReviewPhotoCleanupJob. Поэтому и ON DELETE SET NULL: удалили отзыв мимо приложения —
-- файлы не осиротеют. Только добавляет: старый бэкенд после отката таблицу не видит.
CREATE TABLE review_photos (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    review_id  BIGINT       NULL,
    user_id    BIGINT       NOT NULL,
    object_key VARCHAR(255) NOT NULL,
    position   INT          NOT NULL DEFAULT 0,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_review_photos_review (review_id, position),
    KEY idx_review_photos_user (user_id, created_at),
    KEY idx_review_photos_created (created_at),
    CONSTRAINT fk_review_photos_review FOREIGN KEY (review_id)
        REFERENCES product_reviews (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
