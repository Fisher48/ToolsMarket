-- Повторный импорт: строку списка без артикула иначе не узнать, поэтому товар ищем
-- по точному тексту строки среди уже применённых позиций. Найденный товар несёт
-- сохранённую ссылку на карточку (product.source_url), и поиск по сайту не нужен.
-- Индекс частичный: он обслуживает ровно этот запрос и не растёт на неприменённых строках.
CREATE INDEX IF NOT EXISTS idx_import_item_raw_text_applied
    ON import_item (raw_text) WHERE applied_at IS NOT NULL AND product_id IS NOT NULL;
