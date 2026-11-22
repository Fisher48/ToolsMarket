package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Разбор страниц kraton.ru на сохранённых образцах: сеть не нужна. */
class KratonSourceTest {

    private static final String PRODUCT_URL =
            "https://kraton.ru/catalog/instrument/elektroinstrument/dreli_i_shurupoverty/drel_almaznogo_bureniya_kraton_dsd_1800_120/";

    private static final String BASE_URI = "https://kraton.ru/search/";

    private final KratonSource source = new KratonSource(null, null);

    private static Document fixture(String name) throws IOException {
        try (InputStream in = KratonSourceTest.class.getResourceAsStream("/supplier-fixtures/kraton/" + name)) {
            assertThat(in).as("fixture " + name).isNotNull();
            return Jsoup.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), BASE_URI);
        }
    }

    @Test
    void identifiesItself() {
        assertThat(source.route()).isEqualTo(Route.KRATON);
        assertThat(source.site()).isEqualTo("kraton.ru");
    }

    @Test
    void parsesSearchCardsWithoutPrice() throws IOException {
        List<SearchHit> hits = source.parseSearch(fixture("search-found.html"));

        assertThat(hits).hasSize(6);
        SearchHit drill = hits.stream().filter(h -> PRODUCT_URL.equals(h.url())).findFirst().orElseThrow();
        assertThat(drill.sku()).isEqualTo("3 02 01 040");
        assertThat(drill.title()).contains("Дрель алмазного бурения").contains("1800-120");
        assertThat(hits).allMatch(h -> h.price() == null);
        assertThat(hits).allMatch(h -> h.url().startsWith("https://kraton.ru/catalog/"));
    }

    @Test
    void emptySearchGivesNoHits() throws IOException {
        assertThat(source.parseSearch(fixture("search-empty.html"))).isEmpty();
    }

    @Test
    void hitMatcherFindsSkuWrittenWithoutSpaces() throws IOException {
        List<SearchHit> hits = source.parseSearch(fixture("search-found.html"));

        List<SearchHit> matched = HitMatcher.match("30201040", List.of(), hits);

        assertThat(matched).hasSize(1);
        assertThat(matched.get(0).url()).isEqualTo(PRODUCT_URL);
    }

    @Test
    void parsesProductPage() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.site()).isEqualTo("kraton.ru");
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.name()).contains("Дрель алмазного бурения").contains("1800-120");
        assertThat(product.sku()).isEqualTo("3 02 01 040");
        assertThat(product.price()).isNull();
    }

    @Test
    void breadcrumbsSkipRootsAndProductName() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.breadcrumbs()).containsExactly("Инструмент", "Электроинструмент", "Дрели и шуруповерты");
    }

    @Test
    void specsSkipArticleAndBaseUnit() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.specs()).isEmpty();
    }

    @Test
    void purposeTabBecomesDescription() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.description()).contains("Номинальная мощность 1500 Вт", "Масса 6,9 кг");
    }

    @Test
    void takesLargeGalleryImage() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.imageUrls()).containsExactly(
                "https://cdn.100del.ru/81cde799-6d47-11ee-8280-9cb654851f30_large.webp");
    }

    @Test
    void takesOfficialRetailPriceFromManufacturerPage() throws IOException {
        assertThat(source.parseOfficialPrice(fixture("product.html"))).isEqualByComparingTo("16764");
    }

    @Test
    void pageWithoutRetailBlockGivesNoOfficialPrice() {
        assertThat(source.parseOfficialPrice(Jsoup.parse("<html><body><h1>Товар</h1></body></html>"))).isNull();
    }

    @Test
    void findsBuyOnlineLink() throws IOException {
        assertThat(source.parseBuyOnlineUrl(fixture("product.html"))).isEqualTo(
                "https://100del.ru/catalog/instrumenty-i-oborudovanie/elektroinstrumenty/almaznoe-burenie/"
                        + "drel-almaznogo-bureniya-kraton-dsd-1800-120/");
    }
}
