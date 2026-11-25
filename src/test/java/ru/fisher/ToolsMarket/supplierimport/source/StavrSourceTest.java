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

/** Разбор страниц stavr-tools.ru на сохранённых образцах: сеть не нужна. */
class StavrSourceTest {

    private static final String PRODUCT_URL = "https://stavr-tools.ru/catalog/setevye-dreli-2/drel-stavr-sed-650-10/";

    /** Каталоговый поиск {@code /catalog/?q=}: карточки в разметке {@code .catalog_item .item-title}. */
    private static final String CATALOG_PRODUCT_URL =
            "https://stavr-tools.ru/catalog/setevye-dreli-2/drel-mikser-stavr-sdm-1300-16v/";

    private static final String BASE_URI = "https://stavr-tools.ru/search/";

    private final StavrSource source = new StavrSource(null);

    private static Document fixture(String name) throws IOException {
        try (InputStream in = StavrSourceTest.class.getResourceAsStream("/supplier-fixtures/stavr/" + name)) {
            assertThat(in).as("fixture " + name).isNotNull();
            return Jsoup.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), BASE_URI);
        }
    }

    @Test
    void identifiesItself() {
        assertThat(source.route()).isEqualTo(Route.STAVR);
        assertThat(source.site()).isEqualTo("stavr-tools.ru");
    }

    @Test
    void searchLinksDropTrackingParameter() throws IOException {
        assertThat(source.parseSearchLinks(fixture("search-found.html"))).containsExactly(PRODUCT_URL);
    }

    @Test
    void catalogSearchLinksAreParsed() throws IOException {
        assertThat(source.parseSearchLinks(fixture("search-catalog.html"))).containsExactly(CATALOG_PRODUCT_URL);
    }

    @Test
    void searchLinksAreLimitedToFirstCandidates() throws IOException {
        List<String> links = source.parseSearchLinks(fixture("search-category.html"));

        assertThat(links).hasSize(StavrSource.MAX_CANDIDATES).doesNotHaveDuplicates()
                .allMatch(link -> link.startsWith("https://stavr-tools.ru/catalog/") && !link.contains("?"));
    }

    @Test
    void emptySearchGivesNoLinks() throws IOException {
        assertThat(source.parseSearchLinks(fixture("search-empty.html"))).isEmpty();
    }

    @Test
    void parsesProductPage() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.site()).isEqualTo("stavr-tools.ru");
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.name()).isEqualTo(
                "Дрель безударная 10 мм, БЗП, 650 Вт, STAVR SED 650-10 с регулировкой оборотов");
        assertThat(product.sku()).isEqualTo("9030100440");
        assertThat(product.price()).isEqualByComparingTo("3590");
    }

    @Test
    void hitMatcherFindsProductBySku() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);
        SearchHit hit = new SearchHit(product.sku(), product.name(), product.url(), product.price());

        assertThat(HitMatcher.match("9030100440", List.of(), List.of(hit))).containsExactly(hit);
    }

    @Test
    void breadcrumbsSkipRootsAndProductName() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.breadcrumbs()).containsExactly("Сетевые дрели STAVR");
    }

    @Test
    void parsesSpecifications() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.specs()).hasSize(7).contains(
                new RawSpec("Номинальная потребляемая мощность, Вт", "650"),
                new RawSpec("Патрон", "быстрозажимной, двухмуфтовый"),
                new RawSpec("Масса, кг", "1,4"));
    }

    @Test
    void takesOriginalGalleryImagesWithoutDuplicates() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.imageUrls()).hasSize(9).doesNotHaveDuplicates()
                .allMatch(url -> url.startsWith("https://stavr-tools.ru/upload/iblock/"))
                .noneMatch(url -> url.contains("resize_cache"));
    }

    @Test
    void keepsDescriptionHtml() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.description()).contains("ОБЛАСТЬ ПРИМЕНЕНИЯ", "подходит для сверления металла");
    }

    @Test
    void categoryPageHasNoSku() {
        SupplierProduct product = source.parseProduct(
                Jsoup.parse("<html><body><h1>Сетевые дрели</h1></body></html>", BASE_URI),
                "https://stavr-tools.ru/catalog/setevye-dreli-2/");

        assertThat(product.sku()).isNull();
    }
}
