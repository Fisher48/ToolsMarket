-- Факт предоставления согласия на обработку персональных данных.
--
-- Согласие хранится отдельно от пользователя: фиксируем цель, код и версию
-- документа, дату документа и дату фактического предоставления согласия.
-- IP и User-Agent нужны как доказательство волеизъявления пользователя.

CREATE TABLE IF NOT EXISTS user_consent (
    id               BIGSERIAL PRIMARY KEY,
    user_id          BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    purpose          VARCHAR(64) NOT NULL,
    document_code    VARCHAR(64) NOT NULL,
    document_version VARCHAR(20) NOT NULL,
    document_date    DATE        NOT NULL,
    granted_at       TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ip_address       VARCHAR(64),
    user_agent       VARCHAR(512),
    revoked_at       TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_user_consent_user
    ON user_consent (user_id, granted_at DESC);
