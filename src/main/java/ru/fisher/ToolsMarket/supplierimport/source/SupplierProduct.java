package ru.fisher.ToolsMarket.supplierimport.source;

import java.math.BigDecimal;
import java.util.List;

/**
 * Разобранная страница товара на сайте поставщика.
 *
 * @param price       null, если сайт не показывает цену («по запросу»)
 * @param breadcrumbs крошки без «Главная»/«Каталог» и без названия товара
 * @param description HTML описания как на сайте; санитизируется при применении
 */
public record SupplierProduct(
        String site,
        String url,
        String name,
        String sku,
        BigDecimal price,
        List<String> breadcrumbs,
        List<RawSpec> specs,
        List<String> imageUrls,
        String description) {

    public SupplierProduct withPrice(BigDecimal newPrice) {
        return new SupplierProduct(site, url, name, sku, newPrice, breadcrumbs, specs, imageUrls, description);
    }
}
