-- ============================================================
--  «≈ доставка» на оформлении ближе к тому, что берёт Новая почта (сверка 497 ТТН, 2027-01-01)
--
--  1. np_boxes — цены упаковки НП с 01.12.2026: коробки 2–10 кг 50 ₴ (у нас стояло 15–40), фирменные пакеты
--     бесплатно (стояло 5–10). Подтверждено ТТН: 2, 3 и 5 кг, пакеты 1 кг и S. 10 кг и больше — по прайсу НП,
--     своих ТТН нет, поэтому помечены «цена примерная». Каждая строка меняется, только если цена ещё старая:
--     правку владельца в «Мои коробки» не трогаем.
--  2. np_packing_memory — два новых вида ключей для корзины (PackingHabits): «cart:…» — те же товары без
--     подарков, «kind:…» — тот же набор категорий. Заполняются из уже подтверждённых упаковок. Ключи заказов
--     (без префикса) не меняются.
--  3. orders.np_shown_* — какую цену доставки покупатель видел, когда оформлял (для сверки с НП).
--
--  Аддитивная: старый бэкенд читает только ключи без префикса, новых колонок не видит — откат только образами.
-- ============================================================

ALTER TABLE orders
    ADD COLUMN np_shown_minor     BIGINT NULL,
    ADD COLUMN np_shown_fee_minor BIGINT NULL;

UPDATE np_boxes SET pack_minor = 5000 WHERE code = 'np-2' AND pack_minor = 1500;
UPDATE np_boxes SET pack_minor = 5000 WHERE code = 'np-5' AND pack_minor = 4000;
UPDATE np_boxes SET pack_minor = 5000 WHERE code IS NULL AND name = 'Коробка 3 кг НП' AND pack_minor = 0;
UPDATE np_boxes SET pack_minor = 5000, pack_estimated = 1 WHERE code = 'np-10' AND pack_minor = 4000;
UPDATE np_boxes SET pack_minor = 5000 WHERE code = 'np-2-square' AND pack_minor = 1500;
UPDATE np_boxes SET pack_minor = 5000 WHERE code IN ('np-3', 'np-3-flat') AND pack_minor = 2500;
UPDATE np_boxes SET pack_minor = 11000 WHERE code = 'np-15' AND pack_minor = 5500;
UPDATE np_boxes SET pack_minor = 11000 WHERE code = 'np-20' AND pack_minor = 6500;
UPDATE np_boxes SET pack_minor = 11000 WHERE code = 'np-30' AND pack_minor = 8000;
UPDATE np_boxes SET pack_minor = 0, pack_estimated = 0 WHERE code IN ('np-bag-1', 'np-bag-s') AND pack_minor = 500;
UPDATE np_boxes SET pack_minor = 0 WHERE (code = 'np-bag-05' AND pack_minor = 500)
    OR (code = 'np-bag-m' AND pack_minor = 800) OR (code = 'np-bag-l' AND pack_minor = 1000);

-- Ключ длиннее 1024 байт (большой заказ) GROUP_CONCAT молча обрезал бы.
SET SESSION group_concat_max_len = 1000000;

-- Ключи считаются как в PackingHabits (NpPackingHabitsIT сверяет): строки «товар:вариант:штук» и «категория:штук»,
-- отсортированы побайтно, SHA-256, первые 32 hex. Плоские товары (glaydy, rukava — настройка «Документи») в набор
-- категорий не входят, если в заказе есть что-то ещё. У пакета высота не хранится: она — по толщине товаров.
-- backfill:start
INSERT INTO np_packing_memory (goods_sig, box_key, box_id, length_mm, width_mm, height_mm, uses, last_used_at)
WITH packed AS (
    SELECT s.order_id, s.box_id, b.length_mm, b.width_mm, s.box_confirmed_at,
           IF(b.kind = 'BAG', NULL, s.box_height_mm) AS height_mm,
           CONCAT(BIN_TO_UUID(s.box_id), '@', IF(b.kind = 'BAG', 'bag', s.box_height_mm)) AS box_key
    FROM order_shipments s
    JOIN np_boxes b ON b.id = s.box_id
    WHERE s.active = 1 AND s.box_confirmed_at IS NOT NULL AND (b.kind = 'BAG' OR s.box_height_mm IS NOT NULL)
), goods AS (
    SELECT i.order_id,
           CONCAT(BIN_TO_UUID(i.product_id), ':', COALESCE(BIN_TO_UUID(i.variant_id), 'null')) AS item,
           COALESCE(LOWER(c.slug), '-') AS slug,
           COALESCE(c.slug IN ('glaydy', 'rukava') OR p.slug IN ('glaydy', 'rukava'), 0) AS flat,
           i.quantity AS qty
    FROM order_items i
    LEFT JOIN products pr ON pr.id = i.product_id
    LEFT JOIN categories c ON c.id = pr.category_id
    LEFT JOIN categories p ON p.id = c.parent_id
    WHERE i.gift = 0 AND i.quantity > 0 AND i.order_id IN (SELECT order_id FROM packed)
), items AS (
    SELECT order_id, CONCAT(item, ':', SUM(qty)) AS part FROM goods GROUP BY order_id, item
), only_flat AS (
    SELECT order_id, MIN(flat) AS only_flat FROM goods GROUP BY order_id
), kinds AS (
    SELECT g.order_id, CONCAT(g.slug, ':', SUM(g.qty)) AS part
    FROM goods g JOIN only_flat f ON f.order_id = g.order_id
    WHERE g.flat = 0 OR f.only_flat = 1
    GROUP BY g.order_id, g.slug
), sigs AS (
    SELECT order_id, CONCAT('cart:', LEFT(SHA2(GROUP_CONCAT(part ORDER BY CAST(part AS BINARY) SEPARATOR ','), 256), 32)) AS sig
    FROM items GROUP BY order_id
    UNION ALL
    SELECT order_id, CONCAT('kind:', LEFT(SHA2(GROUP_CONCAT(part ORDER BY CAST(part AS BINARY) SEPARATOR ','), 256), 32))
    FROM kinds GROUP BY order_id
)
SELECT g.sig, k.box_key, MAX(k.box_id), MAX(k.length_mm), MAX(k.width_mm), MAX(k.height_mm), COUNT(*), MAX(k.box_confirmed_at)
FROM packed k JOIN sigs g ON g.order_id = k.order_id
GROUP BY g.sig, k.box_key;
-- backfill:end
