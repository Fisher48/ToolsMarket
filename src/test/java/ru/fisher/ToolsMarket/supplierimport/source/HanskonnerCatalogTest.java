package ru.fisher.ToolsMarket.supplierimport.source;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class HanskonnerCatalogTest {

    static HanskonnerCatalog fixtureCatalog() {
        return new HanskonnerCatalog(fixture("catalog-data.js"), fixture("catalog-feed.js"));
    }

    static String fixture(String name) {
        try (InputStream in = HanskonnerCatalogTest.class.getResourceAsStream(
                "/supplier-fixtures/hanskonner/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void mergesCatalogAndFeedForHanskonner() throws IOException {
        HanskonnerCatalog catalog = fixtureCatalog();

        HanskonnerCatalog.CatalogProduct product = catalog.findBySku("hsg-9675").orElseThrow();

        assertThat(product.sku()).isEqualTo("HSG9675");
        assertThat(product.brand()).isEqualTo("Hanskonner");
        assertThat(product.price()).isEqualByComparingTo("6590");
        assertThat(product.breadcrumbs()).containsExactly("Электроинструмент", "Краскопульты электрические");
        assertThat(product.specs()).extracting(RawSpec::name)
                .contains("Производительность, мл/мин | Краскораспылители электрические", "Тег");
        assertThat(product.images()).containsExactly(
                "https://hanskonner.ru/assets/price-images/HSG9675.jpg",
                "https://hanskonner.ru/assets/price-images/HSG9675-02.jpg",
                "https://cdn.example/hsg9675-feed.jpg");
        assertThat(product.description()).isEqualTo("Универсальный электрический краскопульт.\nВторая строка описания.");
        assertThat(product.nameAliases()).hasSize(1);
    }

    @Test
    void keepsFeedOnlyProductsOfAllBrands() throws IOException {
        HanskonnerCatalog catalog = fixtureCatalog();

        HanskonnerCatalog.CatalogProduct sturm = catalog.findBySku("fsp-12-3 RUS").orElseThrow();

        assertThat(sturm.brand()).isEqualTo("Sturm!");
        assertThat(sturm.price()).isEqualByComparingTo("423");
        assertThat(sturm.specs()).isEmpty();
        assertThat(sturm.description()).isNull();
        assertThat(sturm.images()).containsExactly("https://cdn.example/fsp-12-3.jpg");
        assertThat(sturm.breadcrumbs()).containsExactly("Средства защиты", "Щитки защитные");
    }

    @Test
    void zeroPriceIsTreatedAsMissing() throws IOException {
        HanskonnerCatalog catalog = fixtureCatalog();

        Optional<HanskonnerCatalog.CatalogProduct> zero = catalog.findBySku("HZERO");

        assertThat(zero).isPresent();
        assertThat(zero.orElseThrow().price()).isNull();
    }

    @Test
    void canonicalUrlEncodesSkuAndSkuKeyIgnoresPunctuation() {
        assertThat(HanskonnerCatalog.canonicalUrl("FSP-12-3 rus"))
                .isEqualTo("https://hanskonner.ru/?product=FSP-12-3%20rus");
        assertThat(HanskonnerCatalog.skuKey("hag-9012 te")).isEqualTo("HAG9012TE");
        assertThat(HanskonnerCatalog.skuKey(null)).isEmpty();
    }
}
