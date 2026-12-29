-- Новый раздел «Поставки» (27.12.2026): один номер поставки от первого скрина до последней коробки, документы
-- поставщика, исходные строки, физические коробки, история команд и долговечная очередь уведомлений.
-- Партии, расходы, списания и брони остаются в прежних таблицах; перенос старых поставок — V130.
-- Только добавляет: старый бэкенд новых таблиц и колонок не видит.
-- Откат: DROP новых таблиц (outbox, events, boxes, lines, documents, supplies) после снятия двух внешних ключей
-- preorder_batch_items, затем DROP добавленных колонок и DELETE FROM flyway_schema_history WHERE version IN ('129','130').

-- Незавершённые черновики старого раздела сюда не переносятся: их надо принять или удалить до выкатки.
-- Проверка стоит до первого DDL, поэтому при отказе схема остаётся прежней.
CREATE TEMPORARY TABLE supplies_v4_guard (
    open_drafts INT NOT NULL,
    CONSTRAINT ck_supplies_v4_open_drafts CHECK (open_drafts = 0)
);
INSERT INTO supplies_v4_guard (open_drafts)
SELECT COUNT(*) FROM supply_drafts WHERE status <> 'ACCEPTED';
DROP TEMPORARY TABLE supplies_v4_guard;

CREATE TABLE supplies (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    batch_id         BIGINT       NULL,                      -- = id, появляется при фиксации
    legacy_draft_id  BIGINT       NULL,
    owner_id         BIGINT       NULL,
    supplier_id      BIGINT       NULL,
    title            VARCHAR(255) NOT NULL,
    phase            VARCHAR(20)  NOT NULL,
    transport        VARCHAR(16)  NOT NULL DEFAULT 'ORDERED', -- путь того, что ещё не приехало
    version          BIGINT       NOT NULL DEFAULT 0,
    read_rev         BIGINT       NOT NULL DEFAULT 0,
    review_rev       INT          NOT NULL DEFAULT 1,        -- прежние сверки лежат снимками в supply_events
    cost_rev         BIGINT       NOT NULL DEFAULT 0,
    on_hand          BOOLEAN      NOT NULL DEFAULT FALSE,
    preorder_enabled BOOLEAN      NOT NULL DEFAULT FALSE,
    freight_state    VARCHAR(16)  NOT NULL DEFAULT 'UNKNOWN',
    freight_due      DATE         NULL,
    freight_closed   BOOLEAN      NOT NULL DEFAULT FALSE,
    input_hash       BINARY(32)   NULL,                      -- набор файлов: та же загрузка открывает ту же поставку
    details          JSON         NOT NULL,
    merged_into      BIGINT       NULL,
    deleted_at       TIMESTAMP(6) NULL,
    created_at       TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at       TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    -- удалённая, отменённая или объединённая поставка не мешает загрузить те же скрины снова
    live_input_hash  BINARY(32) GENERATED ALWAYS AS (
        IF(deleted_at IS NULL AND phase NOT IN ('CANCELLED', 'MERGED'), input_hash, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uq_sup_batch (batch_id),
    UNIQUE KEY uq_sup_draft (legacy_draft_id),
    UNIQUE KEY uq_sup_input (live_input_hash),
    KEY ix_sup_work (phase, updated_at, id),
    KEY ix_sup_supplier (supplier_id, updated_at),
    KEY ix_sup_freight (freight_state, freight_due),
    KEY ix_sup_owner (owner_id, updated_at),
    CONSTRAINT fk_sup_batch FOREIGN KEY (batch_id) REFERENCES preorder_batches (id),
    CONSTRAINT fk_sup_merged FOREIGN KEY (merged_into) REFERENCES supplies (id),
    CONSTRAINT ck_sup_phase CHECK (phase IN
        ('READING', 'REVIEW', 'FIXED', 'PARTIAL', 'RECEIVED', 'CANCELLED', 'MERGED')),
    CONSTRAINT ck_sup_transport CHECK (transport IN ('ORDERED', 'IN_TRANSIT', 'CUSTOMS')),
    CONSTRAINT ck_sup_freight CHECK (freight_state IN ('UNKNOWN', 'INCLUDED', 'FREE', 'WAITING', 'INVOICED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE supply_documents (
    id              BIGINT         NOT NULL AUTO_INCREMENT,
    supply_id       BIGINT         NOT NULL,
    legacy_draft_id BIGINT         NULL,
    owner_id        BIGINT         NULL,
    supplier_id     BIGINT         NULL,
    market          VARCHAR(32)    NULL,
    order_no        VARCHAR(160)   NULL,
    order_key       BINARY(32)     NULL,                     -- поставщик + номер заказа без знаков
    -- FALSE: поставка удалена, отменена, объединена, либо человек подтвердил, что повтор номера намеренный
    order_live      BOOLEAN        NOT NULL DEFAULT TRUE,
    ordered_on      DATE           NULL,
    currency        VARCHAR(3)     NULL,
    fx_rate         DECIMAL(12, 4) NULL,
    rate_on         DATE           NULL,
    rate_source     VARCHAR(16)    NULL,
    goods_minor     BIGINT         NULL,
    payable_minor   BIGINT         NULL,
    freight_minor   BIGINT         NULL,
    reading_rev     BIGINT         NOT NULL DEFAULT 0,
    reading_active  BOOLEAN        NOT NULL DEFAULT FALSE,   -- чтение идёт: по этой отметке его двигает таймер
    file_manifest   JSON           NOT NULL,
    readings        JSON           NOT NULL,
    evidence        JSON           NOT NULL,
    state           VARCHAR(16)    NOT NULL,
    created_at      TIMESTAMP(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      TIMESTAMP(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    live_order_key  BINARY(32) GENERATED ALWAYS AS (
        IF(order_live AND state <> 'EXCLUDED', order_key, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uq_doc_draft (legacy_draft_id),
    UNIQUE KEY uq_doc_order (live_order_key),
    KEY ix_doc_order (order_key),
    KEY ix_doc_supply (supply_id, id),
    KEY ix_doc_reading (reading_active),
    KEY ix_doc_supplier (supplier_id, ordered_on),
    CONSTRAINT fk_doc_supply FOREIGN KEY (supply_id) REFERENCES supplies (id),
    CONSTRAINT ck_doc_fx CHECK (fx_rate IS NULL OR fx_rate > 0),
    CONSTRAINT ck_doc_state CHECK (state IN ('READING', 'REVIEW', 'FIXED', 'LEGACY', 'EXCLUDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE supply_lines (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    supply_id         BIGINT       NOT NULL,
    document_id       BIGINT       NOT NULL,                 -- после переноса строки документ остаётся в прежней поставке
    parent_id         BIGINT       NULL,                     -- строка, которую разделили
    origin_line_id    BIGINT       NULL,                     -- откуда скопировали
    legacy_item_id    BIGINT       NULL,
    source_key        VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    position_no       INT          NOT NULL,
    title_original    TEXT         NULL,
    title_ru          TEXT         NULL,
    variant_original  TEXT         NULL,
    variant_ru        TEXT         NULL,
    product_id        BINARY(16)   NULL,
    variant_id        BINARY(16)   NULL,
    qty_ordered       INT          NULL,
    qty_received      INT          NOT NULL DEFAULT 0,
    qty_replaced      INT          NOT NULL DEFAULT 0,
    qty_closed        INT          NOT NULL DEFAULT 0,       -- не ждём: отменено или закрыто как недостача
    qty_grown         INT          NOT NULL DEFAULT 0,       -- сколько из заказанных добавлено исправлением «приехало больше»
    unit_fx_minor     BIGINT       NULL,
    gross_fx_minor    BIGINT       NULL,
    discount_fx_minor BIGINT       NOT NULL DEFAULT 0,
    net_fx_minor      BIGINT       NULL,
    net_uah_minor     BIGINT       NULL,
    weight_g          INT          NULL,
    memory_key        BINARY(32)   NULL,
    match_state       VARCHAR(16)  NOT NULL,
    line_state        VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    facts             JSON         NOT NULL,
    proof             JSON         NOT NULL,
    created_at        TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_line_source (document_id, source_key),
    UNIQUE KEY uq_line_legacy (legacy_item_id),
    KEY ix_line_supply (supply_id, position_no, id),
    KEY ix_line_product (product_id, variant_id, id),
    KEY ix_line_memory (memory_key, id),
    KEY ix_line_parent (parent_id),
    CONSTRAINT fk_line_supply FOREIGN KEY (supply_id) REFERENCES supplies (id),
    CONSTRAINT fk_line_doc FOREIGN KEY (document_id) REFERENCES supply_documents (id),
    CONSTRAINT fk_line_parent FOREIGN KEY (parent_id) REFERENCES supply_lines (id),
    CONSTRAINT ck_line_qty CHECK ((qty_ordered IS NULL OR qty_ordered > 0)
        AND qty_received >= 0 AND qty_replaced >= 0 AND qty_closed >= 0 AND qty_grown >= 0),
    CONSTRAINT ck_line_variant CHECK (variant_id IS NULL OR product_id IS NOT NULL),
    CONSTRAINT ck_line_weight CHECK (weight_g IS NULL OR weight_g > 0),
    CONSTRAINT ck_line_state CHECK (line_state IN
        ('ACTIVE', 'SKIPPED', 'NOT_IN_DOCUMENT', 'SPLIT', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE supply_boxes (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    supply_id      BIGINT       NOT NULL,
    box_no         INT          NOT NULL,
    state          VARCHAR(16)  NOT NULL,
    counted_by     BIGINT       NULL,
    posted_by      BIGINT       NULL,
    received_at    TIMESTAMP(6) NULL,
    posted_at      TIMESTAMP(6) NULL,
    reversed_at    TIMESTAMP(6) NULL,
    counts         JSON         NOT NULL,
    discrepancies  JSON         NOT NULL,
    price_checks   JSON         NULL,                        -- подтверждённая цена продажи каждой позиции
    result         JSON         NULL,
    created_at     TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    open_supply_id BIGINT GENERATED ALWAYS AS (IF(state = 'COUNTING', supply_id, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uq_box_no (supply_id, box_no),
    UNIQUE KEY uq_box_open (open_supply_id),                 -- одна незакрытая коробка на поставку
    KEY ix_box_posted (supply_id, posted_at),
    CONSTRAINT fk_box_supply FOREIGN KEY (supply_id) REFERENCES supplies (id),
    CONSTRAINT ck_box_state CHECK (state IN ('COUNTING', 'POSTED', 'VOID', 'REVERSED', 'LEGACY'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE supply_events (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    supply_id     BIGINT       NULL,                         -- NULL: команда вне поставки (поставщики, старые остатки)
    version       BIGINT       NOT NULL,
    actor_id      BIGINT       NULL,
    actor_key     VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_key   BINARY(16)   NOT NULL,
    request_hash  BINARY(32)   NOT NULL,
    event_type    VARCHAR(48)  NOT NULL,
    line_id       BIGINT       NULL,
    box_id        BIGINT       NULL,
    memory_key    BINARY(32)   NULL,
    serial_key    BINARY(32)   NULL,
    reason        VARCHAR(500) NULL,
    before_data   JSON         NULL,
    after_data    JSON         NOT NULL,
    response_data JSON         NOT NULL,
    created_at    TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_event_command (actor_key, command_key),    -- повтор той же команды
    UNIQUE KEY uq_event_version (supply_id, version),        -- одна команда — одна версия
    UNIQUE KEY uq_event_serial (serial_key),
    KEY ix_event_history (supply_id, id),
    KEY ix_event_memory (memory_key, event_type, id),
    KEY ix_event_line (line_id, id),
    KEY ix_event_box (box_id, id),
    CONSTRAINT fk_event_supply FOREIGN KEY (supply_id) REFERENCES supplies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE notification_outbox (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    event_key    BINARY(32)   NOT NULL,
    kind         VARCHAR(48)  NOT NULL,
    recipient_id BIGINT       NOT NULL,
    payload      JSON         NOT NULL,
    state        VARCHAR(12)  NOT NULL DEFAULT 'PENDING',
    attempts     INT          NOT NULL DEFAULT 0,
    available_at TIMESTAMP(6) NOT NULL,
    claimed_at   TIMESTAMP(6) NULL,
    claimed_by   VARCHAR(64)  NULL,
    sent_at      TIMESTAMP(6) NULL,
    last_error   VARCHAR(500) NULL,
    created_at   TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_notice_event (event_key),
    KEY ix_notice_next (state, available_at, id),
    KEY ix_notice_claim (state, claimed_at),
    CONSTRAINT ck_notice_state CHECK (state IN
        ('PENDING', 'SENDING', 'SENT', 'FAILED', 'UNCERTAIN', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Группа одинаковых по цене штук одной строки из одной коробки: unit_from — номер первой штуки в строке.
ALTER TABLE preorder_batch_items
    ADD COLUMN supply_line_id BIGINT       NULL,
    ADD COLUMN supply_box_id  BIGINT       NULL,
    ADD COLUMN unit_from      INT          NULL,
    ADD COLUMN receipt_kind   VARCHAR(16)  NULL,             -- NORMAL/DAMAGED/REPLACEMENT/SURPLUS/LEGACY/LEGACY_PLAN
    ADD COLUMN physical_at    TIMESTAMP(6) NULL,             -- когда приехала эта коробка, а не первая
    ADD COLUMN part_of_id     BIGINT NULL,                   -- приход, от которого отделены: часть его штук оказалась другим товаром
    ADD UNIQUE KEY uq_receipt_unit (supply_line_id, unit_from),
    ADD KEY ix_receipt_box (supply_box_id, id),
    ADD KEY ix_receipt_time (physical_at, id),
    ADD KEY ix_receipt_part (part_of_id),
    ADD CONSTRAINT fk_receipt_line FOREIGN KEY (supply_line_id) REFERENCES supply_lines (id),
    ADD CONSTRAINT fk_receipt_box FOREIGN KEY (supply_box_id) REFERENCES supply_boxes (id);

-- fifo_origin_id: место в очереди списания, если партию разделили. receipt_unit_id: один приход — одна партия.
-- cost_guessed: штуки нашли на полке, закупка взята от последней известной партии.
ALTER TABLE stock_lots
    ADD COLUMN fifo_origin_id  BIGINT NULL,
    ADD COLUMN receipt_unit_id BIGINT NULL,
    ADD COLUMN cost_guessed    TINYINT(1) NOT NULL DEFAULT 0,
    ADD UNIQUE KEY uq_lot_receipt (receipt_unit_id),
    ADD KEY ix_lot_fifo (product_id, variant_id, fifo_origin_id, id);

ALTER TABLE batch_expenses
    ADD COLUMN supply_source_key BINARY(32) NULL,            -- тот же сбор того же документа не добавить дважды
    ADD COLUMN allocation_data   JSON       NULL,
    ADD UNIQUE KEY uq_expense_source (supply_source_key);

ALTER TABLE ai_jobs
    ADD COLUMN image_manifest JSON NULL;

ALTER TABLE suppliers
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;

-- price_version растёт при каждой смене цены или зачёркнутой цены: подтверждение цены при приёмке сверяется с ней.
-- shelf_*: решение о скрытом товаре (показать, когда приедет / оставить скрытым) — кто, когда и почему.
ALTER TABLE products
    ADD COLUMN price_version  BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN shelf_plan     VARCHAR(16)  NULL,             -- LATER/KEEP_HIDDEN/SHOWN
    ADD COLUMN shelf_reason   VARCHAR(500) NULL,
    ADD COLUMN shelf_admin_id BIGINT       NULL,
    ADD COLUMN shelf_at       TIMESTAMP(6) NULL;
