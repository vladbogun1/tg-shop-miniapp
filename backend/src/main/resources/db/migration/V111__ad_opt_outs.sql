-- Покупатели, отказавшиеся от передачи событий в TikTok: отказ действует на всех устройствах и для будущих переходов.
CREATE TABLE ad_opt_outs (
    telegram_user_id BIGINT    NOT NULL,
    created_at       TIMESTAMP NOT NULL,
    PRIMARY KEY (telegram_user_id)
);
