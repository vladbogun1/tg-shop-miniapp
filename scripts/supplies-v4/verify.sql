-- После V124, только чтение. Первая выборка обязана быть пустой.
SELECT 'поставка не перенесена' AS what, b.id AS id
FROM preorder_batches b LEFT JOIN supplies s ON s.batch_id = b.id AND s.id = b.id WHERE s.id IS NULL
UNION ALL
SELECT 'черновик без документа', d.id
FROM supply_drafts d LEFT JOIN supply_documents x ON x.legacy_draft_id = d.id WHERE x.id IS NULL
UNION ALL
SELECT 'позиция без строки', i.id
FROM preorder_batch_items i LEFT JOIN supply_lines l ON l.legacy_item_id = i.id AND l.id = i.supply_line_id
WHERE l.id IS NULL
UNION ALL
SELECT 'строка отличается от позиции', l.id
FROM supply_lines l JOIN preorder_batch_items i ON i.id = l.legacy_item_id
WHERE NOT (l.product_id <=> i.product_id) OR NOT (l.variant_id <=> i.variant_id)
   OR NOT (l.unit_fx_minor <=> i.unit_price_fx) OR NOT (l.qty_ordered <=> i.qty_ordered)
UNION ALL
SELECT 'принятая поставка без коробки', s.id
FROM supplies s LEFT JOIN supply_boxes x ON x.supply_id = s.id WHERE s.phase = 'RECEIVED' AND x.id IS NULL
UNION ALL
SELECT 'неоткрытая поставка с коробкой', s.id
FROM supplies s JOIN supply_boxes x ON x.supply_id = s.id WHERE s.phase <> 'RECEIVED'
UNION ALL
SELECT 'не все страницы в документе', x.id
FROM supply_documents x JOIN supply_drafts d ON d.id = x.legacy_draft_id
WHERE COALESCE(d.file_ids, '') <> ''
  AND JSON_LENGTH(x.file_manifest, '$.files') <> 1 + LENGTH(d.file_ids) - LENGTH(REPLACE(d.file_ids, ',', ''))
UNION ALL
SELECT 'нет начальной истории', s.id
FROM supplies s LEFT JOIN supply_events e ON e.supply_id = s.id AND e.version = 0 WHERE e.id IS NULL
UNION ALL
SELECT 'лишнее уведомление', id FROM notification_outbox;

-- Отпечаток того, что перенос менять не вправе: сравнить с тем же запросом до V123.
SELECT (SELECT CONCAT(COUNT(*), ':', SUM(CRC32(CONCAT_WS('|', id, HEX(product_id), HEX(variant_id), kind, batch_item_id,
                                                        qty_in, qty_left, unit_cost_minor)))) FROM stock_lots)        AS lots,
       (SELECT CONCAT(COUNT(*), ':', SUM(CRC32(CONCAT_WS('|', id, batch_id, HEX(product_id), HEX(variant_id), qty_ordered,
                                                        qty_arrived, unit_price_fx, weight_g, manual_extra_minor))))
        FROM preorder_batch_items)                                                                                   AS items,
       (SELECT CONCAT(COUNT(*), ':', SUM(CRC32(CONCAT_WS('|', id, batch_id, batch_item_id, kind, amount_minor, currency,
                                                        fx_rate)))) FROM batch_expenses)                             AS expenses,
       (SELECT CONCAT(COUNT(*), ':', SUM(CRC32(CONCAT_WS('|', HEX(id), stock, price_minor)))) FROM products)         AS products;
