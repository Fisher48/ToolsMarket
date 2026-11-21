package ru.fisher.ToolsMarket.supplierimport.source;

import java.math.BigDecimal;

/**
 * Карточка из выдачи поиска на сайте поставщика.
 *
 * @param sku   артикул, как его показывает сайт (может быть null)
 * @param url   абсолютная ссылка на страницу товара
 * @param price цена из карточки выдачи (может быть null)
 */
public record SearchHit(String sku, String title, String url, BigDecimal price) {
}
