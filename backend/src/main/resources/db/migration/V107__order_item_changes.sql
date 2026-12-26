-- История состава заказа (26.12.2026): что заменили, убрали, добавили — кто, когда и почему. Раньше строка
-- order_items просто удалялась, и в журнале оставалось «удалена позиция #1427» без названия.
-- before_* / after_* — снимки строки до и после; нет «до» = добавили, нет «после» = убрали. Id строк без внешнего
-- ключа: строки, о которой запись, в order_items уже может не быть. Возвраты и обмены живут в своих таблицах.
-- Только добавляет: старый бэкенд после отката таблицу не видит.
-- Откат: DROP TABLE order_item_changes; DELETE FROM flyway_schema_history WHERE version = '107';
CREATE TABLE order_item_changes (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    order_id            BINARY(16)   NOT NULL,
    kind                VARCHAR(16)  NOT NULL,           -- ADDED/REMOVED/REPLACED/QUANTITY/VARIANT/PRIZE_SWAPPED/MERGED_IN
    before_item_id      BIGINT       NULL,
    before_product_id   BINARY(16)   NULL,
    before_variant_id   BINARY(16)   NULL,
    before_title        VARCHAR(255) NULL,               -- NULL при заполненном before_item_id = название не сохранилось
    before_variant_name VARCHAR(128) NULL,
    before_price_minor  BIGINT       NULL,
    before_gift         BOOLEAN      NULL,
    before_quantity     INT          NULL,
    after_item_id       BIGINT       NULL,
    after_product_id    BINARY(16)   NULL,
    after_variant_id    BINARY(16)   NULL,
    after_title         VARCHAR(255) NULL,
    after_variant_name  VARCHAR(128) NULL,
    after_price_minor   BIGINT       NULL,
    after_gift          BOOLEAN      NULL,
    after_quantity      INT          NULL,
    new_line            BOOLEAN      NOT NULL DEFAULT FALSE, -- строка «после» появилась с этой записью
    from_order_id       BINARY(16)   NULL,               -- MERGED_IN: из какого заказа
    total_before_minor  BIGINT       NULL,
    total_after_minor   BIGINT       NULL,
    reason              VARCHAR(24)  NULL,               -- OUT_OF_STOCK/CUSTOMER_ASKED/MISTAKE
    customer_notified   BOOLEAN      NOT NULL DEFAULT FALSE,
    customer_hidden     BOOLEAN      NOT NULL DEFAULT FALSE, -- приз закрытого кейса: покупателю не показывать никогда
    admin_name          VARCHAR(255) NULL,
    created_at          TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_order_item_changes_order (order_id, id),
    CONSTRAINT fk_order_item_changes_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Старые удаления из журнала админов: кто и когда известно, название — нет.
INSERT INTO order_item_changes (order_id, kind, before_item_id, admin_name, created_at)
SELECT o.id, 'REMOVED', CAST(SUBSTRING_INDEX(a.details, '#', -1) AS UNSIGNED), a.admin_name, a.created_at
FROM admin_audit_log a
         JOIN orders o ON BIN_TO_UUID(o.id) = a.entity_id
WHERE a.action = 'ORDER_ITEM_REMOVE'
  AND a.entity_type = 'ORDER'
  AND a.details REGEXP '^удалена позиция #[0-9]{1,18}$'
ORDER BY a.id;
