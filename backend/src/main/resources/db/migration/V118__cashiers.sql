-- ============================================================
-- V118 — касса monobank у каждого ФОПа
--
--  * cashiers — касса продавца: токен эквайринга (зашифрован, как ключи Новой почты в V113) и коды ставок его пРРО.
--    Первая — MONOBANK_TOKEN сервера (key_source = ENV), её коды ставок остаются в настройках «Оплата и чеки».
--    Нет строки — у продавца нет своей кассы, его заказы оплачивают через первую.
--  * payment_invoices.seller_id — чья касса выставила счёт: опрос, возврат и чеки идут через неё же. NULL — первая.
--
--  Аддитивная. Откат образами безопасен, пока второй кассой не выставлено ни одного счёта: прежняя версия спросит
--  о нём первую кассу и не узнает об оплате.
-- ============================================================

CREATE TABLE cashiers (
    seller_id     BINARY(16)   NOT NULL,
    key_source    VARCHAR(8)   NOT NULL,
    sealed_key    VARCHAR(512) NULL,
    key_tail      VARCHAR(4)   NULL,
    merchant_id   VARCHAR(64)  NULL,
    merchant_name VARCHAR(255) NULL,
    tax_codes     VARCHAR(64)  NOT NULL DEFAULT '',
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (seller_id),
    CONSTRAINT fk_cashiers_seller FOREIGN KEY (seller_id) REFERENCES sellers (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO cashiers (seller_id, key_source)
SELECT id, 'ENV' FROM sellers WHERE id = UNHEX('00000000000000000000000000000001');

ALTER TABLE payment_invoices ADD COLUMN seller_id BINARY(16) NULL;
