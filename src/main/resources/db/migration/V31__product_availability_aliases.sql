-- История алиасов для импорта наличия из 1С: названия, артикулы и коды
-- меняются у поставщика со временем. Алиас хранит прежнее/текущее значение
-- и позволяет следующим выгрузкам находить тот же товар.

CREATE TABLE IF NOT EXISTS product_availability_alias (
    id               BIGSERIAL    PRIMARY KEY,
    product_id       BIGINT       NOT NULL REFERENCES product (id) ON DELETE CASCADE,
    alias_type       VARCHAR(16)  NOT NULL,
    raw_value        VARCHAR(1024) NOT NULL,
    normalized_value VARCHAR(512) NOT NULL,
    source           VARCHAR(32)  NOT NULL DEFAULT 'AVAILABILITY_IMPORT',
    auto_matched     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_seen_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_product_availability_alias_type
        CHECK (alias_type IN ('NAME', 'SKU', 'CODE'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_product_availability_alias_value
    ON product_availability_alias (product_id, alias_type, normalized_value);

CREATE INDEX IF NOT EXISTS idx_product_availability_alias_lookup
    ON product_availability_alias (alias_type, normalized_value);
