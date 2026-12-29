-- Заказ на сайте без входа: контакт гостя (признак гостевого заказа - orders.guest_locale), очередь писем
-- и почтовый ящик магазина.
-- Только добавление: старый бэкенд с этой схемой работает, откат — сменой образов.
ALTER TABLE orders
    ADD COLUMN guest_locale VARCHAR(5) NULL COMMENT 'заполнено = заказ гостя, язык писем; контакт в order_guests';

CREATE TABLE order_guests (
    order_id             BINARY(16)   NOT NULL,
    email                VARCHAR(254) NOT NULL,
    link_version         INT          NOT NULL DEFAULT 1 COMMENT 'увеличили — старые ссылки и cookie не действуют',
    idem_key_hash        BINARY(32)   NULL COMMENT 'NULL у заказа-замены',
    phone_key            VARCHAR(16)  NOT NULL COMMENT 'последние 9 цифр телефона',
    ip_hash              BINARY(32)   NULL,
    access_failures      INT          NOT NULL DEFAULT 0 COMMENT 'неверные последние цифры телефона',
    access_failures_from TIMESTAMP    NULL,
    link_sent_at         TIMESTAMP    NULL,
    created_at           TIMESTAMP    NOT NULL,
    PRIMARY KEY (order_id),
    UNIQUE KEY uq_order_guests_idem (idem_key_hash),
    KEY ix_order_guests_phone (phone_key),
    KEY ix_order_guests_ip (ip_hash, created_at),
    KEY ix_order_guests_email (email),
    CONSTRAINT fk_order_guests_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE
);

CREATE TABLE mail_outbox (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    dedupe_key      VARCHAR(160) NOT NULL,
    kind            VARCHAR(48)  NOT NULL,
    ref_id          BINARY(16)   NULL COMMENT 'к чему относится письмо (заказ)',
    recipient       VARCHAR(254) NOT NULL,
    subject         VARCHAR(255) NOT NULL,
    html            MEDIUMTEXT   NULL COMMENT 'стирается после отправки: в письме личная ссылка',
    body_text       MEDIUMTEXT   NULL,
    status          VARCHAR(10)  NOT NULL DEFAULT 'PENDING',
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP    NOT NULL,
    last_error      VARCHAR(255) NULL,
    created_at      TIMESTAMP    NOT NULL,
    finished_at     TIMESTAMP    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_mail_outbox_key (dedupe_key),
    KEY ix_mail_outbox_due (status, next_attempt_at),
    KEY ix_mail_outbox_ref (ref_id, id)
);

CREATE TABLE mail_account (
    id           TINYINT      NOT NULL COMMENT 'всегда 1',
    address      VARCHAR(254) NOT NULL,
    password_enc VARCHAR(512) NOT NULL COMMENT 'пароль приложения, AES-GCM; ключ - из JWT_SECRET этого сервера',
    updated_at   TIMESTAMP    NOT NULL,
    updated_by   BIGINT       NOT NULL,
    PRIMARY KEY (id)
);
