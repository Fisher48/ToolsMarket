-- Товар может состоять только в одной категории.
--
-- Исторические дубли product_category (товар 638 в категориях 43 и 44)
-- почищены вручную в прод-БД до применения миграции, поэтому здесь только
-- уникальный индекс. Архив удалённых связей не ведём.

CREATE UNIQUE INDEX IF NOT EXISTS uk_product_category_product
    ON product_category (product_id);
