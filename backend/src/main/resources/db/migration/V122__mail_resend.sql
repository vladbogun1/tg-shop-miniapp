-- Отправка писем через Resend со своего домена; ящик из mail_account остаётся запасным путём.
-- Только добавление: старый бэкенд с этой схемой работает, откат — сменой образов.
CREATE TABLE mail_resend (
    id           TINYINT      NOT NULL COMMENT 'всегда 1',
    address      VARCHAR(254) NOT NULL COMMENT 'отправитель на подтверждённом домене',
    key_enc      VARCHAR(512) NOT NULL COMMENT 'ключ API, AES-GCM; ключ шифра - из JWT_SECRET этого сервера',
    problem      VARCHAR(16)  NULL COMMENT 'почему последнее письмо не взял Resend; NULL = взял',
    problem_text VARCHAR(255) NULL,
    problem_at   TIMESTAMP    NULL,
    updated_at   TIMESTAMP    NOT NULL,
    updated_by   BIGINT       NOT NULL,
    PRIMARY KEY (id)
);
