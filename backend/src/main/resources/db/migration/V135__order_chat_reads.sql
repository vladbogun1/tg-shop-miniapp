-- «Прочитано» в чате заказа у каждого админа своё: до какого сообщения покупателя он дочитал.
-- order_messages.read_at остаётся общим: по нему покупатель видит ✓✓.
-- Только новая таблица: старый бэкенд с ней работает, откат — образами (SQL отката: DROP TABLE order_chat_reads).

CREATE TABLE order_chat_reads (
    admin_id        BIGINT     NOT NULL COMMENT 'admin_users.telegram_user_id',
    order_id        BINARY(16) NOT NULL,
    last_message_id BIGINT     NOT NULL COMMENT 'последнее прочитанное сообщение покупателя',
    read_at         TIMESTAMP  NOT NULL,
    PRIMARY KEY (admin_id, order_id),
    KEY ix_order_chat_reads_order (order_id),
    CONSTRAINT fk_order_chat_reads_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Всё, что уже прочитано кем-то до этого обновления, прочитано у всех: старые чаты не всплывают.
INSERT INTO order_chat_reads (admin_id, order_id, last_message_id, read_at)
SELECT a.telegram_user_id, m.order_id, MAX(m.id), MAX(m.read_at)
FROM order_messages m
CROSS JOIN admin_users a
WHERE m.sender_type = 'CUSTOMER' AND m.read_at IS NOT NULL
GROUP BY a.telegram_user_id, m.order_id;
