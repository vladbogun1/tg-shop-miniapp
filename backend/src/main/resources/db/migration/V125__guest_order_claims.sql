-- Гость добавляет свой заказ в кабинет: код на почту, указанную при заказе.
-- Только добавление: откат — сменой образов.
CREATE TABLE guest_claim_codes (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    user_id      BIGINT       NOT NULL COMMENT 'кто просит (telegram_user_id)',
    email        VARCHAR(254) NOT NULL,
    code_hash    BINARY(32)   NOT NULL COMMENT 'HMAC: сам код не хранится',
    attempts     INT          NOT NULL DEFAULT 0,
    created_at   TIMESTAMP    NOT NULL,
    expires_at   TIMESTAMP    NOT NULL,
    confirmed_at TIMESTAMP    NULL,
    PRIMARY KEY (id),
    KEY ix_guest_claim_codes_user (user_id, id),
    KEY ix_guest_claim_codes_email (email, created_at),
    KEY ix_guest_claim_codes_created (created_at)
);
