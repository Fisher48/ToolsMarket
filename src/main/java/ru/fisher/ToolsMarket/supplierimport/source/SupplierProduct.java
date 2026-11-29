package ru.fisher.ToolsMarket.supplierimport.source;

import java.math.BigDecimal;
import java.util.List;

/**
 * Разобранная страница товара на сайте поставщика.
 *
 * @param price         цена, которую нужно показать; null, если сайт не показывает цену
 * @param breadcrumbs   крошки без «Главная»/«Каталог» и без названия товара
 * @param description   HTML описания как на сайте; санитизируется при применении
 * @param officialPrice официальная цена (РРЦ) или null, если её на сайте нет
 * @param priceSite     сайт, откуда реально взята цена; null — совпадает с {@code site}
 * @param priceUrl      ссылка на страницу, откуда взята цена; null — совпадает с {@code url}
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
        String description,
        BigDecimal officialPrice,
        String priceSite,
        String priceUrl) {

    public SupplierProduct(String site, String url, String name, String sku, BigDecimal price,
                           List<String> breadcrumbs, List<RawSpec> specs, List<String> imageUrls,
                           String description) {
        this(site, url, name, sku, price, breadcrumbs, specs, imageUrls, description, null, null, null);
    }

    public SupplierProduct withPrice(BigDecimal newPrice) {
        return new SupplierProduct(site, url, name, sku, newPrice, breadcrumbs, specs, imageUrls,
                description, officialPrice, priceSite, priceUrl);
    }

    /** Цена, сайт и ссылка на неё: для Kraton РРЦ с производителя или резервная цена 100del. */
    public SupplierProduct withPriceDetails(BigDecimal newPrice, BigDecimal newOfficialPrice,
                                            String newPriceSite, String newPriceUrl) {
        return new SupplierProduct(site, url, name, sku, newPrice, breadcrumbs, specs, imageUrls,
                description, newOfficialPrice, newPriceSite, newPriceUrl);
    }
}
