-- ============================================================
-- V117 — продавцы (ФОПы): чей заказ, сколько прокручено, лимит года
--
--  * sellers — продавец появляется вместе со своим кабинетом Новой почты и живёт под тем же id. main = 1 ровно у
--    одного: ему достаются новые заказы, пока правило не «по обороту». share — доля оборота (0 = не участвует).
--  * seller_years — лимит оборота на год и доход мимо магазина. Нет строки — лимит не задан.
--  * orders.seller_id — продавец заказа, закрепляется при оформлении. NULL (минуту после выкатки заказы пишет ещё
--    прежняя версия) — основной продавец; через несколько минут его вписывает OrderSellerJobs.
--
--  Кому достались старые заказы: есть действующая ТТН, созданная ключом, — продавец её кабинета; открытый без
--  ТТН (или с удалённой) — кабинет, который создаёт ТТН сейчас; закрытый — кабинет последней ТТН; остальные — первый.
--
--  Аддитивная: откат — образами. Прежняя версия выбирает кабинет по np_accounts.creating, новая ведёт её вместе с
--  sellers.main; кабинет, добавленный или выбранный ПОСЛЕ отката, при возвращении на новую версию надо добавить в
--  sellers руками.
-- ============================================================

CREATE TABLE sellers (
    id         BINARY(16)  NOT NULL,
    name       VARCHAR(60) NOT NULL,
    share      INT         NOT NULL DEFAULT 0,
    main       TINYINT(1)  NULL,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_sellers_main (main)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO sellers (id, name, main, created_at)
SELECT id, name, creating, created_at FROM np_accounts;

CREATE TABLE seller_years (
    seller_id          BINARY(16) NOT NULL,
    year               SMALLINT   NOT NULL,
    limit_minor        BIGINT     NULL,
    other_income_minor BIGINT     NOT NULL DEFAULT 0,
    PRIMARY KEY (seller_id, year),
    CONSTRAINT fk_seller_years_seller FOREIGN KEY (seller_id) REFERENCES sellers (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE orders ADD COLUMN seller_id BINARY(16) NULL;

UPDATE orders o
SET o.updated_at = o.updated_at,
    o.seller_id = COALESCE(
        (SELECT s.np_account_id FROM order_shipments s JOIN sellers x ON x.id = s.np_account_id
         WHERE s.order_id = o.id AND s.origin = 'API' AND s.active = 1
         ORDER BY s.created_at DESC LIMIT 1),
        IF(o.status IN ('NEW', 'APPROVED')
               AND NOT EXISTS (SELECT 1 FROM order_shipments s2 WHERE s2.order_id = o.id AND s2.origin = 'API' AND s2.active = 1),
           (SELECT id FROM sellers WHERE main = 1), NULL),
        (SELECT s.np_account_id FROM order_shipments s JOIN sellers x ON x.id = s.np_account_id
         WHERE s.order_id = o.id AND s.origin = 'API'
         ORDER BY s.created_at DESC LIMIT 1),
        UNHEX('00000000000000000000000000000001'));

ALTER TABLE orders
    ADD KEY idx_orders_seller (seller_id, status),
    ADD CONSTRAINT fk_orders_seller FOREIGN KEY (seller_id) REFERENCES sellers (id);
