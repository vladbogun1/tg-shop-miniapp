-- Раздел «Реклама»: размеченные ссылки, переходы, расход, рекламная метка заказа, очередь событий TikTok.
-- Только новые таблицы: старый бэкенд с ними работает, откат — образами (SQL отката: DROP этих пяти таблиц).

CREATE TABLE ad_links (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    code         VARCHAR(16)  NOT NULL COMMENT 'utm_content / startapp=ad_<code>; не меняется',
    name         VARCHAR(120) NOT NULL,
    placement    VARCHAR(24)  NOT NULL,
    target_type  VARCHAR(16)  NOT NULL,
    target_id    BINARY(16)   NULL COMMENT 'товар или категория: адрес строится по текущему slug',
    target_query VARCHAR(120) NULL,
    locale       VARCHAR(2)   NOT NULL DEFAULT 'uk',
    request_id   VARCHAR(64)  NULL COMMENT 'повторное нажатие «Создать» не плодит ссылки',
    system_link  BOOLEAN      NOT NULL DEFAULT FALSE,
    created_by   BIGINT       NULL,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    archived_at  TIMESTAMP    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_ad_links_code (code),
    UNIQUE KEY uq_ad_links_request (request_id)
);

-- Переходы из TikTok без нашего кода (ссылку вставили без метки) собираются здесь.
INSERT INTO ad_links (code, name, placement, target_type, locale, system_link)
VALUES ('tiktok', 'TikTok без метки', 'TIKTOK_PROMOTE', 'HOME', 'uk', TRUE);

CREATE TABLE ad_spend (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    link_id        BIGINT        NOT NULL,
    spend_date     DATE          NOT NULL,
    amount_minor   BIGINT        NOT NULL COMMENT 'гривны, копейки; 0 = подтверждено, что расхода не было',
    input_currency VARCHAR(3)    NOT NULL,
    input_minor    BIGINT        NOT NULL,
    fx_rate        DECIMAL(10,4) NULL,
    updated_by     BIGINT        NULL,
    updated_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_ad_spend_day (link_id, spend_date),
    CONSTRAINT fk_ad_spend_link FOREIGN KEY (link_id) REFERENCES ad_links (id)
);

CREATE TABLE ad_touches (
    id               BINARY(16)   NOT NULL COMMENT 'случайный ключ, который хранит браузер',
    link_id          BIGINT       NOT NULL,
    surface          VARCHAR(8)   NOT NULL,
    ttclid_hash      CHAR(64)     NULL COMMENT 'один клик TikTok = один переход',
    ttclid           VARCHAR(512) NULL COMMENT 'только при включённой отправке в TikTok, стирается через 90 дней',
    landing_path     VARCHAR(255) NULL,
    login_id         BINARY(16)   NULL COMMENT 'начатый вход через бота',
    telegram_user_id BIGINT       NULL,
    clicked_at       TIMESTAMP    NOT NULL,
    bound_at         TIMESTAMP    NULL,
    checkout_at      TIMESTAMP    NULL,
    consent          VARCHAR(8)   NULL COMMENT 'GRANTED / DENIED: передача событий в TikTok',
    consent_at       TIMESTAMP    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_ad_touches_ttclid (ttclid_hash),
    KEY ix_ad_touches_link (link_id, clicked_at),
    KEY ix_ad_touches_user (telegram_user_id, clicked_at),
    KEY ix_ad_touches_login (login_id),
    KEY ix_ad_touches_clicked (clicked_at),
    CONSTRAINT fk_ad_touches_link FOREIGN KEY (link_id) REFERENCES ad_links (id)
);

CREATE TABLE order_attribution (
    order_id       BINARY(16) NOT NULL,
    link_id        BIGINT     NOT NULL,
    touch_id       BINARY(16) NOT NULL,
    clicked_at     TIMESTAMP  NOT NULL,
    ordered_at     TIMESTAMP  NOT NULL,
    inherited_from BINARY(16) NULL COMMENT 'метка перешла от заказа, который влили в этот',
    PRIMARY KEY (order_id),
    KEY ix_order_attribution_link (link_id, clicked_at),
    KEY ix_order_attribution_clicked (clicked_at),
    CONSTRAINT fk_order_attribution_link FOREIGN KEY (link_id) REFERENCES ad_links (id)
);

CREATE TABLE marketing_outbox (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    dedupe_key      VARCHAR(80)  NOT NULL COMMENT 'он же event_id для TikTok',
    event           VARCHAR(32)  NOT NULL,
    touch_id        BINARY(16)   NOT NULL,
    payload         JSON         NOT NULL,
    status          VARCHAR(8)   NOT NULL DEFAULT 'PENDING',
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP    NOT NULL,
    last_error      VARCHAR(255) NULL,
    occurred_at     TIMESTAMP    NOT NULL,
    finished_at     TIMESTAMP    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_marketing_outbox_key (dedupe_key),
    KEY ix_marketing_outbox_due (status, next_attempt_at),
    KEY ix_marketing_outbox_touch (touch_id)
);
