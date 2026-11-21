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

/** Разбор страниц b2b.bohrer.ru на сохранённых образцах: сеть не нужна. */
class BohrerSourceTest {

    private static final String PRODUCT_URL = "https://b2b.bohrer.ru/catalog/kiyanki/26972/";

    private static final String BASE_URI = "https://b2b.bohrer.ru/search/";

    private final BohrerSource source = new BohrerSource(null);

    private static Document fixture(String name) throws IOException {
        try (InputStream in = BohrerSourceTest.class.getResourceAsStream("/supplier-fixtures/bohrer/" + name)) {
            assertThat(in).as("fixture " + name).isNotNull();
            return Jsoup.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), BASE_URI);
        }
    }

    @Test
    void identifiesItself() {
        assertThat(source.route()).isEqualTo(Route.BOHRER);
        assertThat(source.site()).isEqualTo("b2b.bohrer.ru");
    }

    @Test
    void parsesSearchCardsWithRetailPrice() throws IOException {
        List<SearchHit> hits = source.parseSearch(fixture("search-found.html"));

        assertThat(hits).hasSize(2);
        SearchHit first = hits.get(0);
        assertThat(first.sku()).isEqualTo("45013245");
        assertThat(first.title()).isEqualTo("Киянка Bohrer 450 г. рукоятка фибергласс с резиновым покрытием");
        assertThat(first.url()).isEqualTo(PRODUCT_URL);
        assertThat(first.price()).isEqualByComparingTo("549");

        SearchHit second = hits.get(1);
        assertThat(second.sku()).isEqualTo("45013345");
        assertThat(second.title()).endsWith("(круглый боек, белая резина)");
        assertThat(second.price()).isEqualByComparingTo("718");
    }

    @Test
    void emptySearchGivesNoHits() throws IOException {
        assertThat(source.parseSearch(fixture("search-empty.html"))).isEmpty();
    }

    @Test
    void parsesProductPage() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.site()).isEqualTo("b2b.bohrer.ru");
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.name()).isEqualTo("Киянка Bohrer 450 г. рукоятка фибергласс с резиновым покрытием");
        assertThat(product.sku()).isEqualTo("45013245");
        assertThat(product.price()).isEqualByComparingTo("549");
    }

    @Test
    void breadcrumbsSkipCatalogRootAndProductName() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.breadcrumbs()).containsExactly(
                "Ручной инструмент", "Ударно-забивной инструмент", "Молотки, кувалды, киянки", "Киянки");
    }

    @Test
    void parsesSpecifications() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.specs()).hasSize(5).contains(
                new RawSpec("Бренд", "BOHRER"),
                new RawSpec("Вид инструмента", "Киянка"),
                new RawSpec("Материал корпуса", "Резина"));
    }

    @Test
    void takesOriginalImageWithoutDuplicates() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.imageUrls()).containsExactly(
                "https://b2b.bohrer.ru/upload/iblock/2bb/2bbea11b1e08e98a6c4a6de59b635655.jpg");
    }

    @Test
    void keepsDescriptionHtml() throws IOException {
        SupplierProduct product = source.parseProduct(fixture("product.html"), PRODUCT_URL);

        assertThat(product.description()).contains("Киянка используется при укладке строительного материала");
    }

    @Test
    void ignoresPriceThatIsNotPublicRetail() {
        Document wholesale = Jsoup.parse("""
                <html><body><h1>Товар</h1>
                <div class="b2b-price-compare" data-b2b-price-state="account">
                  <div class="b2b-price-compare__label">Ваша цена</div>
                  <div class="b2b-price-compare__primary">400 ₽</div></div>
                </body></html>""", BASE_URI);

        assertThat(source.parseProduct(wholesale, PRODUCT_URL).price()).isNull();
    }

    @Test
    void ignoresPublicPriceWithoutRrcLabel() {
        Document other = Jsoup.parse("""
                <html><body><h1>Товар</h1>
                <div class="b2b-price-compare" data-b2b-price-state="public">
                  <div class="b2b-price-compare__label">Опт</div>
                  <div class="b2b-price-compare__primary">400 ₽</div></div>
                </body></html>""", BASE_URI);

        assertThat(source.parseProduct(other, PRODUCT_URL).price()).isNull();
    }
}
