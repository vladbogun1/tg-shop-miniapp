-- Самовывоз: наличные при получении (26.12.2026).
--
--  * Новый вариант «Наличными при получении»: kind ON_DELIVERY и только PICKUP. Наложку на НП он не включает:
--    та по-прежнему под настройкой payment.onDeliveryEnabled.
--  * Предоплата — это «часть сейчас, остальное наложкой», при самовывозе она не имеет смысла: только Новая почта.
--
-- Тип нарочно старый: бэкенд до этой версии прячет ON_DELIVERY, пока выключена настройка, так что откат образами
-- безопасен (при самовывозе останется полная оплата онлайн). Новый kind он показал бы как онлайн-оплату.
--
-- Номер 108: 107 занят веткой feat/order-item-history (она уедет позже — перенумеровать её выше).

UPDATE payment_options
   SET delivery_methods = 'WAREHOUSE,POSTOMAT,DOORS'
 WHERE requires_prepayment = TRUE
   AND delivery_methods IS NULL;

-- Наличные — первыми в списке. Описания нет: что и когда платить, оформление говорит само.
UPDATE payment_options SET sort_order = sort_order + 1;

INSERT INTO payment_options (id, title, description, requires_prepayment, prepayment_minor, sort_order, active, kind,
                             delivery_methods)
VALUES (UNHEX('44444444444444444444444444444444'),
        'Наличными при получении',
        NULL,
        FALSE, 0, 0, TRUE, 'ON_DELIVERY', 'PICKUP');

INSERT INTO content_translations (entity_type, entity_id, field, locale, text, source_hash, origin)
SELECT 'PAYMENT_OPTION', p.id, 'title', t.locale, t.text, SHA2(p.title, 256), 'MANUAL'
  FROM payment_options p
  JOIN (
        SELECT 'uk' AS locale, 'Готівкою при отриманні' AS text
        UNION ALL SELECT 'en', 'Cash on pickup'
       ) t
 WHERE p.id = UNHEX('44444444444444444444444444444444')
ON DUPLICATE KEY UPDATE text = VALUES(text), source_hash = VALUES(source_hash), origin = 'MANUAL';
