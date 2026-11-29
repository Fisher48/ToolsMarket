-- Импорт из списка поставщика: колонка B — артикул или модель с сайта.
-- Значение хранится отдельно от sku: sku — итоговый артикул товара, а source_sku —
-- то, что дал поставщик. Для дублей B (C30TBF и т.п.) это модель, а не артикул.
ALTER TABLE import_item
    ADD COLUMN IF NOT EXISTS source_sku          VARCHAR(100),
    ADD COLUMN IF NOT EXISTS source_sku_is_model BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS source_name         VARCHAR(512);
