package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Разбор страниц sturmtools.ru на сохранённых образцах: сеть не нужна. */
class SturmSourceTest {

    private static final String PRODUCT_URL =
            "https://sturmtools.ru/catalog/molotki/molotok_slesarnyy_600_g_kovannyy_boek_fiberglasovaya_rukoyatka_sturm/";

    private static final String BASE_URI = "https://sturmtools.ru/search/";

    private final SturmSource source = new SturmSource(null);

    private static Document fixture(String name) throws IOException {
        try (InputStream in = SturmSourceTest.class.getResourceAsStream("/supplier-fixtures/sturm/" + name)) {
            assertThat(in).as("fixture " + name).isNotNull();
            return Jsoup.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), BASE_URI);
        }
    }

    @Test
    void identifiesItself() {
        assertThat(source.route()).isEqualTo(Route.STURM);
        assertThat(source.site()).isEqualTo("sturmtools.ru");
    }

    @Test
    void parsesSearchResultCard() throws IOException {
        var hits = source.parseSearch(fixture("search-found.html"));

        assertThat(hits).hasSize(1);
        SearchHit hit = hits.get(0);
        assertThat(hit.sku()).isEqualTo("1010-02-FR0600");
        assertThat(hit.title()).isEqualTo("Молоток слесарный, 600 г, кованный боек, фибергласовая рукоятка Sturm!");
        assertThat(hit.url()).isEqualTo(PRODUCT_URL);
        assertThat(hit.price()).isEqualByComparingTo("640");
    }

    @Test
    void emptySearchGivesNoHits() throws IOException {
        assertThat(source.parseSearch(fixture("search-empty.html"))).isEmpty();
    }

    @Test
    void parsesProductPage() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.site()).isEqualTo("sturmtools.ru");
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.name()).isEqualTo("Молоток слесарный, 600 г, кованный боек, фибергласовая рукоятка Sturm!");
        assertThat(product.sku()).isEqualTo("1010-02-FR0600");
        assertThat(product.price()).isEqualByComparingTo("640");
    }

    @Test
    void breadcrumbsSkipCatalogRootAndProductName() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.breadcrumbs()).containsExactly(
                "Ручной инструмент", "Слесарный инструмент", "Ручной ударный инструмент", "Молотки");
    }

    @Test
    void parsesSpecifications() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.specs()).contains(
                new RawSpec("Масса нетто (в собранном, рабочем состоянии, но без аксессуаров) (кг)", "0,8"),
                new RawSpec("Вес рабочей части (гр)", "600"),
                new RawSpec("Расширенная гарантия", "Нет"));
        assertThat(product.specs()).hasSize(15);
    }

    @Test
    void parsesGalleryImagesWithoutDuplicates() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.imageUrls()).hasSize(4)
                .allMatch(url -> url.startsWith("https://sturmtools.ru/upload/"))
                .doesNotHaveDuplicates();
    }

    @Test
    void keepsDescriptionHtml() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.description()).contains("Преимущества", "Обрезиненная анатомическая рукоятка");
    }
}
