-- «Что нового»: журнал обновлений магазина для админов и отметка, до какой записи каждый админ дочитал.
-- Только новые таблицы: старый бэкенд с ними работает, откат — образами (SQL отката: DROP этих двух таблиц).

CREATE TABLE release_notes (
    id            BIGINT      NOT NULL AUTO_INCREMENT COMMENT 'порядок публикации: по нему считается «непрочитано»',
    version       VARCHAR(20) NOT NULL COMMENT 'v3.83.0',
    version_order BIGINT      NOT NULL COMMENT 'версия числом: 3.9 раньше 3.10',
    released_on   DATE        NOT NULL,
    content       JSON        NOT NULL COMMENT 'заголовок, пункты, «обратите внимание», «было / стало»',
    published_at  TIMESTAMP   NOT NULL,
    updated_at    TIMESTAMP   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_release_notes_version (version_order)
);

CREATE TABLE release_note_seen (
    admin_id     BIGINT    NOT NULL COMMENT 'admin_users.telegram_user_id',
    last_note_id BIGINT    NOT NULL,
    seen_at      TIMESTAMP NOT NULL,
    PRIMARY KEY (admin_id)
);
