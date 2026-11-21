-- Импорт товаров из Excel-списка с поиском у поставщиков.
--
-- 1) product получает ссылку на карточку-источник: по ней повторный импорт
--    сразу парсит карточку, без поиска по сайту.
-- 2) import_job / import_item — черновик импорта. Обработка длится часами и
--    должна переживать рестарт и деплой, поэтому состояние хранится в БД,
--    а каталог меняется только при «Применить».

ALTER TABLE product
    ADD COLUMN IF NOT EXISTS source_url        VARCHAR(1024),
    ADD COLUMN IF NOT EXISTS source_site       VARCHAR(100),
    ADD COLUMN IF NOT EXISTS source_checked_at TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_product_source_url ON product (source_url);

CREATE TABLE IF NOT EXISTS import_job (
    id                 BIGSERIAL PRIMARY KEY,
    file_name          VARCHAR(255) NOT NULL,
    status             VARCHAR(30)  NOT NULL,
    total              INT          NOT NULL DEFAULT 0,
    processed          INT          NOT NULL DEFAULT 0,
    created_by_user_id BIGINT REFERENCES users (id) ON DELETE SET NULL,
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at        TIMESTAMP,
    error              TEXT
);

CREATE TABLE IF NOT EXISTS import_item (
    id                BIGSERIAL PRIMARY KEY,
    job_id            BIGINT       NOT NULL REFERENCES import_job (id) ON DELETE CASCADE,
    row_num           INT          NOT NULL,
    raw_text          VARCHAR(1024) NOT NULL,
    route             VARCHAR(30),
    status            VARCHAR(30)  NOT NULL,
    decision          VARCHAR(30),
    approved          BOOLEAN      NOT NULL DEFAULT FALSE,
    rejected          BOOLEAN      NOT NULL DEFAULT FALSE,
    product_id        BIGINT REFERENCES product (id) ON DELETE SET NULL,
    sku               VARCHAR(100),
    name              VARCHAR(512),
    source_url        VARCHAR(1024),
    source_site       VARCHAR(100),
    current_price     NUMERIC(12, 2),
    official_price    NUMERIC(12, 2),
    proposed_price    NUMERIC(12, 2),
    final_price       NUMERIC(12, 2),
    price_evidence    JSONB,
    breadcrumbs       JSONB,
    category_id       BIGINT REFERENCES category (id) ON DELETE SET NULL,
    category_proposal JSONB,
    specs             JSONB,
    image_urls        JSONB,
    description       TEXT,
    message           TEXT,
    applied_at        TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_import_item_job_status ON import_item (job_id, status);
