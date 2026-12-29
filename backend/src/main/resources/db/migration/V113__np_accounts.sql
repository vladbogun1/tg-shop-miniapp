-- ============================================================
-- V113 — кабинеты Новой почты (несколько ключей API)
--
--  * np_accounts — кабинеты: зашифрованный ключ, отправитель, открыт или закрыт. Ровно один создаёт новые ТТН
--    (creating = 1, у остальных NULL; уникальность держит база).
--  * order_shipments.np_account_id — чьим ключом создана ТТН: править, удалять и печатать её может только он.
--
--  Первый кабинет — ключ из .env сервера (key_source = 'ENV', в базе его нет) и нынешний отправитель; к нему
--  привязаны все ТТН, созданные ключом. NULL у ТТН origin = 'API' (их ещё минуту пишет прежняя версия) — тоже он.
--
--  Аддитивная: откат — только образами, но лишь пока кабинет один: старая версия знает только ключ из .env.
--  system.np.sender остаётся на месте для отката.
-- ============================================================

CREATE TABLE np_accounts (
    id          BINARY(16)   NOT NULL,
    name        VARCHAR(60)  NOT NULL,
    -- ENV = NOVAPOSHTA_API_KEY сервера, SEALED = sealed_key, NONE = ключа нет (стёрт)
    key_source  VARCHAR(8)   NOT NULL,
    sealed_key  VARCHAR(512) NULL,
    key_tail    VARCHAR(4)   NULL,
    sender_json TEXT         NULL,
    creating    TINYINT(1)   NULL,
    closed      TINYINT(1)   NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_np_accounts_creating (creating)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO np_accounts (id, name, key_source, sender_json, creating)
VALUES (UNHEX('00000000000000000000000000000001'), 'Основной', 'ENV',
        (SELECT setting_value FROM shop_settings WHERE setting_key = 'system.np.sender'), 1);

ALTER TABLE order_shipments
    ADD COLUMN np_account_id BINARY(16) NULL,
    ADD KEY idx_order_shipments_np_account (np_account_id);

UPDATE order_shipments
SET np_account_id = UNHEX('00000000000000000000000000000001'), updated_at = updated_at
WHERE origin = 'API' AND np_account_id IS NULL;
