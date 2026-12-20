-- Маркетплейсы (Rozetka), этап 1 (21.12.2026): кабинет, привязки товаров, теневой
-- журнал заказов площадки. Заказы магазина здесь НЕ создаются и остатки на площадку НЕ отправляются — это следующие
-- миграции. Только добавляет: старый бэкенд после отката эти таблицы не видит.

-- Кабинет продавца на площадке. Пароль — AES-256-GCM ключом MARKETPLACE_MASTER_KEY (только из окружения прода),
-- associated data = канал + id строки: строка, скопированная в другой кабинет, не расшифруется.
-- Покупателей (ФИО, телефон) и сырые ответы API здесь не храним.
CREATE TABLE marketplace_accounts (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    -- ROZETKA; один кабинет на канал
    channel           VARCHAR(16)  NOT NULL,
    username          VARCHAR(128) NULL,
    password_enc      VARCHAR(512) NULL,
    -- магазин, в который вошли (market_id из POST /sites): смена учётки на другой магазин видна сразу
    market_id         BIGINT       NULL,
    market_title      VARCHAR(255) NULL,
    -- OFF — ничего не ходит на площадку; SHADOW — только чтение (заказы и товары), без записи у нас и у них
    mode              VARCHAR(16)  NOT NULL DEFAULT 'OFF',
    -- комиссия площадки с цены продажи, базисные пункты: 1080 = 10,8 %; цена на площадке её покрывает
    commission_bp     INT          NOT NULL DEFAULT 1080,
    -- заказы площадки прочитаны по это время (changed_from следующего опроса минус перекрытие)
    orders_cursor     TIMESTAMP    NULL,
    last_check_at     TIMESTAMP    NULL,
    last_check_ok     BOOLEAN      NULL,
    last_error        VARCHAR(500) NULL,
    last_poll_at      TIMESTAMP    NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_marketplace_accounts_channel (channel)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Привязка товара площадки к нашему SKU (товар или вариант). Одна карточка площадки — один наш SKU и наоборот.
-- sku_key = hex(product_id) + ':' + hex(variant_id) или ':-' — нормализованный ключ, т.к. UNIQUE пропускает NULL.
CREATE TABLE marketplace_listings (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    account_id            BIGINT       NOT NULL,
    external_item_id      BIGINT       NOT NULL,
    external_title        VARCHAR(500) NULL,
    product_id            BINARY(16)   NOT NULL,
    variant_id            BINARY(16)   NULL,
    sku_key               VARCHAR(80)  NOT NULL,
    -- ACTIVE | PAUSED (пауза — синк этой карточки не идёт)
    status                VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    -- что площадка показала при последнем чтении (только для сверки, наш склад этим не меняется)
    external_stock        INT          NULL,
    external_price_minor  BIGINT       NULL,
    external_seen_at      TIMESTAMP    NULL,
    -- доплата к цене этого товара на площадке сверх цены сайта, базисные пункты (0 = ровно цена сайта после комиссии)
    extra_markup_bp       INT          NOT NULL DEFAULT 0,
    created_by_admin_id   BIGINT       NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    created_at            TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_marketplace_listings_item (account_id, external_item_id),
    UNIQUE KEY uq_marketplace_listings_sku (account_id, sku_key),
    KEY idx_marketplace_listings_product (product_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Заказ площадки. На этапе 1 — только теневой журнал (state SHADOW/CONFLICT), order_id пустой.
CREATE TABLE marketplace_orders (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    account_id            BIGINT       NOT NULL,
    external_order_id     BIGINT       NOT NULL,
    -- заказ магазина, когда он будет создан (этап импорта)
    order_id              BINARY(16)   NULL,
    external_status       INT          NOT NULL,
    external_status_group INT          NULL,
    total_minor           BIGINT       NOT NULL DEFAULT 0,
    -- SHADOW — прочитан, все строки привязаны; CONFLICT — есть непривязанные строки или не хватает остатка
    state                 VARCHAR(16)  NOT NULL,
    conflict_reason       VARCHAR(500) NULL,
    -- sha-256 статуса и строк: меняется — пишем, не меняется — только last_seen_at
    snapshot_hash         VARCHAR(64)  NOT NULL,
    external_created_at   TIMESTAMP    NULL,
    external_updated_at   TIMESTAMP    NULL,
    first_seen_at         TIMESTAMP    NOT NULL,
    last_seen_at          TIMESTAMP    NOT NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    created_at            TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_marketplace_orders_external (account_id, external_order_id),
    UNIQUE KEY uq_marketplace_orders_order (order_id),
    KEY idx_marketplace_orders_state (account_id, state, external_created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Строки заказа площадки (покупки). listing_id пустой — товар площадки не привязан к нашему SKU.
CREATE TABLE marketplace_order_items (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    marketplace_order_id  BIGINT       NOT NULL,
    external_purchase_id  BIGINT       NOT NULL,
    external_item_id      BIGINT       NOT NULL,
    title                 VARCHAR(500) NULL,
    quantity              INT          NOT NULL,
    price_minor           BIGINT       NOT NULL,
    listing_id            BIGINT       NULL,
    -- строка заказа магазина (этап импорта)
    order_item_id         BINARY(16)   NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_marketplace_order_items_purchase (marketplace_order_id, external_purchase_id),
    KEY idx_marketplace_order_items_listing (listing_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
