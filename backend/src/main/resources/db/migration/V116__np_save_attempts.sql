-- ============================================================
-- V116 — начатые создания ТТН
--
--  np_save_attempts: строка пишется ДО запроса InternetDocument.save и стирается вместе с сохранением ТТН у нас.
--  Осталась — ответа не было, и ТТН могла создаться: повтор сначала ищет её в том же кабинете. Пока строка есть,
--  ключ кабинета не стереть, а сам кабинет не удалить (внешний ключ).
--
--  Раньше об этом помнила настройка system.np.uncertain.<заказ> = <мс>[:<кабинет>]; её строки переносятся и остаются
--  на месте для отката. Аддитивная: откат — образами. V114–V115 заняты веткой поставок.
-- ============================================================

CREATE TABLE np_save_attempts (
    order_id   BINARY(16)   NOT NULL,
    account_id BINARY(16)   NOT NULL,
    sent_at    TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (order_id),
    KEY idx_np_save_attempts_account (account_id),
    CONSTRAINT fk_np_save_attempts_account FOREIGN KEY (account_id) REFERENCES np_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO np_save_attempts (order_id, account_id, sent_at)
SELECT UUID_TO_BIN(m.order_uuid), a.id, FROM_UNIXTIME(m.ms / 1000)
FROM (SELECT SUBSTRING(setting_key, CHAR_LENGTH('system.np.uncertain.') + 1) AS order_uuid,
             CAST(SUBSTRING_INDEX(setting_value, ':', 1) AS UNSIGNED)        AS ms,
             IF(LOCATE(':', setting_value) > 0, SUBSTRING_INDEX(setting_value, ':', -1),
                '00000000-0000-0000-0000-000000000001')                      AS account_uuid
      FROM shop_settings
      WHERE setting_key LIKE 'system.np.uncertain.%'
        AND setting_value REGEXP '^[0-9]{12,14}(:[0-9a-f-]{36})?$') m
         JOIN np_accounts a ON a.id = UUID_TO_BIN(m.account_uuid)
WHERE IS_UUID(m.order_uuid);
