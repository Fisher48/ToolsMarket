package ru.fisher.ToolsMarket.supplierimport.model;

import java.math.BigDecimal;

/** Одно предложение цены с конкретного сайта (хранится в import_item.price_evidence). */
public record PriceOffer(String site, String url, BigDecimal price) {
}
