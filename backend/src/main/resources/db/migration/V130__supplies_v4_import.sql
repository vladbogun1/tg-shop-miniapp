-- Перенос прежних поставок в новый раздел (V129): номера те же, партии, остатки, расходы, списания и брони
-- не меняются, уведомления не создаются. Работает от того состояния, которое есть на момент выкатки.
-- Откат — вместе с V129.

INSERT INTO supplies (id, batch_id, legacy_draft_id, owner_id, supplier_id, title, phase, transport,
                      preorder_enabled, freight_state, freight_closed, details, created_at, updated_at)
SELECT b.id, b.id, d.id, d.admin_id, b.supplier_id, b.title,
       CASE b.status WHEN 'ARRIVED' THEN 'RECEIVED' WHEN 'CANCELLED' THEN 'CANCELLED' ELSE 'FIXED' END,
       IF(b.status IN ('IN_TRANSIT', 'CUSTOMS'), b.status, 'ORDERED'),
       b.preorder_open,
       IF(EXISTS (SELECT 1 FROM batch_expenses e WHERE e.batch_id = b.id AND e.kind = 'FREIGHT'),
          'INVOICED', 'UNKNOWN'),
       b.costs_final,
       JSON_OBJECT('schemaVersion', 1, 'legacy', CAST('true' AS JSON), 'legacyCreator', b.created_by),
       b.created_at, b.updated_at
FROM preorder_batches b
         LEFT JOIN supply_drafts d ON d.batch_id = b.id AND d.status = 'ACCEPTED'
ORDER BY b.id;

-- Документ есть у каждой поставки; без черновика — исторический, без оригинала.
INSERT INTO supply_documents (supply_id, legacy_draft_id, owner_id, supplier_id, order_no, currency, fx_rate,
                              file_manifest, readings, evidence, state, created_at)
SELECT s.id, d.id, s.owner_id, s.supplier_id,
       IF(JSON_TYPE(JSON_EXTRACT(d.state, '$.doc.docNo')) = 'STRING',
          NULLIF(LEFT(TRIM(JSON_UNQUOTE(JSON_EXTRACT(d.state, '$.doc.docNo'))), 160), ''), NULL),
       b.currency, IF(b.currency = 'UAH' OR b.fx_rate <= 0, NULL, b.fx_rate),
       JSON_OBJECT('schemaVersion', 1, 'files', JSON_ARRAY(), 'legacyFileIds', COALESCE(d.file_ids, '')),
       JSON_OBJECT('schemaVersion', 1, 'legacyState', JSON_EXTRACT(d.state, '$')),
       JSON_OBJECT('schemaVersion', 1, 'trusted', CAST('false' AS JSON)),
       'LEGACY', s.created_at
FROM supplies s
         JOIN preorder_batches b ON b.id = s.batch_id
         LEFT JOIN supply_drafts d ON d.id = s.legacy_draft_id
ORDER BY s.id;

-- Страницы документа по порядку (pos); уже удалённая страница остаётся с пометкой.
UPDATE supply_documents x
    JOIN supply_drafts d ON d.id = x.legacy_draft_id
SET x.file_manifest = JSON_OBJECT('schemaVersion', 1, 'files', COALESCE((
    SELECT JSON_ARRAYAGG(JSON_OBJECT('pos', j.pos, 'id', j.file_id, 'sha256', f.content_sha256, 'page', f.page,
                                     'missing', IF(f.id IS NULL, CAST('true' AS JSON), CAST('false' AS JSON))))
    FROM JSON_TABLE(CONCAT('[', d.file_ids, ']'), '$[*]'
                    COLUMNS (pos FOR ORDINALITY, file_id BIGINT PATH '$')) j
             LEFT JOIN ai_files f ON f.id = j.file_id), JSON_ARRAY()))
WHERE d.file_ids REGEXP '^[0-9]+(,[0-9]+)*$';

-- Тот же ключ, что считает SupplyOrderKey: поставщик + номер, только латиница и цифры. Сначала все ключи без
-- права на уникальность, затем его получает последний документ неотменённой поставки: повтор номера в старых
-- данных не роняет перенос.
UPDATE supply_documents
SET order_live = FALSE,
    order_key  = UNHEX(SHA2(CONCAT('v1|', supplier_id, '|',
                                   REGEXP_REPLACE(UPPER(order_no), '[^0-9A-Z]', '')), 256))
WHERE order_no IS NOT NULL
  AND supplier_id IS NOT NULL
  AND REGEXP_REPLACE(UPPER(order_no), '[^0-9A-Z]', '') <> '';

UPDATE supply_documents x
    JOIN (SELECT MAX(d.id) AS id
          FROM supply_documents d
                   JOIN supplies s ON s.id = d.supply_id
          WHERE d.order_key IS NOT NULL
            AND s.phase <> 'CANCELLED'
          GROUP BY d.order_key) last ON last.id = x.id
SET x.order_live = TRUE;

-- Закупочные строки — по фактическим позициям партии, а не по прочитанному ИИ. qty_arrived бывает пустым у
-- принятой партии: заказанное количество вместо него не подставляем.
INSERT INTO supply_lines (supply_id, document_id, legacy_item_id, source_key, position_no, product_id, variant_id,
                          qty_ordered, qty_received, qty_closed, unit_fx_minor, gross_fx_minor, net_fx_minor,
                          net_uah_minor, weight_g, match_state, facts, proof)
SELECT s.id, d.id, i.id, CONCAT('legacy-', i.id),
       ROW_NUMBER() OVER (PARTITION BY i.batch_id ORDER BY i.id),
       i.product_id, i.variant_id, NULLIF(GREATEST(i.qty_ordered, 0), 0),
       IF(b.status = 'ARRIVED', GREATEST(COALESCE(i.qty_arrived, 0), 0), 0),
       CASE b.status
           WHEN 'ARRIVED' THEN GREATEST(0, i.qty_ordered - COALESCE(i.qty_arrived, 0))
           WHEN 'CANCELLED' THEN GREATEST(0, i.qty_ordered)
           ELSE 0 END,
       i.unit_price_fx, i.unit_price_fx * i.qty_ordered, i.unit_price_fx * i.qty_ordered,
       CASE
           WHEN b.currency = 'UAH' THEN i.unit_price_fx * i.qty_ordered
           WHEN b.fx_rate > 0 THEN ROUND(i.unit_price_fx * i.qty_ordered * b.fx_rate, 0)
           END,
       IF(i.weight_g > 0, i.weight_g, NULL), 'LEGACY',
       JSON_OBJECT('schemaVersion', 1, 'legacy', CAST('true' AS JSON), 'legacyArrived', i.qty_arrived),
       JSON_OBJECT('schemaVersion', 1, 'trusted', CAST('false' AS JSON))
FROM preorder_batch_items i
         JOIN preorder_batches b ON b.id = i.batch_id
         JOIN supplies s ON s.batch_id = b.id
         JOIN supply_documents d ON d.supply_id = s.id
ORDER BY i.batch_id, i.id;

-- Принятая поставка — одна историческая коробка; отдельных коробок старый раздел не знал.
INSERT INTO supply_boxes (supply_id, box_no, state, received_at, posted_at, counts, discrepancies, result)
SELECT b.id, 1, 'LEGACY', b.arrived_at, b.arrived_at,
       JSON_OBJECT('schemaVersion', 1), JSON_OBJECT('schemaVersion', 1, 'items', JSON_ARRAY(), 'decisions', JSON_ARRAY(), 'prices', JSON_ARRAY()),
       JSON_OBJECT('schemaVersion', 1, 'legacy', CAST('true' AS JSON), 'batchId', b.id)
FROM preorder_batches b
WHERE b.status = 'ARRIVED'
ORDER BY b.id;

-- receipt_kind остаётся пустым у строк ещё едущих партий: их до первой коробки может принять и старый бэкенд.
UPDATE preorder_batch_items i
    JOIN supply_lines l ON l.legacy_item_id = i.id
    LEFT JOIN supply_boxes x ON x.supply_id = l.supply_id AND x.state = 'LEGACY'
SET i.supply_line_id = l.id,
    i.supply_box_id  = x.id,
    i.receipt_kind   = IF(x.id IS NULL, NULL, 'LEGACY'),
    i.physical_at    = x.received_at;

INSERT INTO supply_events (supply_id, version, actor_key, command_key, request_hash, event_type, after_data,
                           response_data)
SELECT id, 0, 'migration', UUID_TO_BIN(UUID()), UNHEX(SHA2(CONCAT('supply-v4|', id), 256)), 'IMPORTED',
       JSON_OBJECT('schemaVersion', 1, 'phase', phase, 'legacyDraftId', legacy_draft_id),
       JSON_OBJECT('supplyId', id, 'version', 0)
FROM supplies
ORDER BY id;
