-- Перед выкаткой раздела «Поставки» (V119–V120), только чтение. Строка «СТОП» = выкатывать нельзя,
-- «к сведению» = перенесётся как есть, сверить глазами.
SELECT 'СТОП: открытый черновик старого раздела' AS what, d.id AS id, d.status AS detail
FROM supply_drafts d WHERE d.status <> 'ACCEPTED'
UNION ALL
SELECT 'СТОП: черновик без поставки', d.id, d.batch_id
FROM supply_drafts d LEFT JOIN preorder_batches b ON b.id = d.batch_id
WHERE d.status = 'ACCEPTED' AND b.id IS NULL
UNION ALL
SELECT 'СТОП: несколько черновиков у поставки', d.batch_id, COUNT(*)
FROM supply_drafts d WHERE d.status = 'ACCEPTED' GROUP BY d.batch_id HAVING COUNT(*) > 1
UNION ALL
SELECT 'СТОП: черновик с нечитаемым JSON', d.id, '' FROM supply_drafts d WHERE NOT JSON_VALID(d.state)
UNION ALL
SELECT 'СТОП: позиция без поставки', i.id, i.batch_id
FROM preorder_batch_items i LEFT JOIN preorder_batches b ON b.id = i.batch_id WHERE b.id IS NULL
UNION ALL
SELECT 'СТОП: партия с невозможным остатком', l.id, CONCAT(l.qty_in, '/', l.qty_left)
FROM stock_lots l WHERE l.qty_left < 0 OR l.qty_in < l.qty_left
UNION ALL
SELECT 'к сведению: принята, а количество прихода пустое', i.id, i.batch_id
FROM preorder_batch_items i JOIN preorder_batches b ON b.id = i.batch_id
WHERE b.status = 'ARRIVED' AND i.qty_arrived IS NULL
UNION ALL
SELECT 'к сведению: партии не равны приходу', i.id, CONCAT(i.qty_arrived, '/', SUM(l.qty_in))
FROM preorder_batch_items i JOIN stock_lots l ON l.batch_item_id = i.id
GROUP BY i.id, i.qty_arrived HAVING SUM(l.qty_in) <> i.qty_arrived;
