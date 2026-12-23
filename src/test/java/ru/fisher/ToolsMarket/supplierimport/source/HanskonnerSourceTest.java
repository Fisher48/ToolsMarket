package ru.fisher.ToolsMarket.supplierimport.source;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HanskonnerSourceTest {

    private final HanskonnerSource source = new HanskonnerSource(HanskonnerCatalogTest.fixtureCatalog());

    @Test
    void declaresHanskonnerRouteAndSite() {
        assertThat(source.route()).isEqualTo(Route.HANSKONNER);
        assertThat(source.site()).isEqualTo("hanskonner.ru");
    }

    @Test
    void searchBySkuReturnsCanonicalHit() throws IOException {
        List<SearchHit> hits = source.search("HSG9675");

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).sku()).isEqualTo("HSG9675");
        assertThat(hits.get(0).url()).isEqualTo("https://hanskonner.ru/?product=HSG9675");
        assertThat(hits.get(0).price()).isEqualByComparingTo("6590");
    }

    @Test
    void searchByTitleReturnsHanskonnerButNotSturm() throws IOException {
        List<SearchHit> hits = source.search("Краскопульт Hanskonner, 750Вт, 0-1200мл/мин");

        assertThat(hits).extracting(SearchHit::sku).containsExactly("HSG9675");
        assertThat(source.search("Кувалда 1000г которая никогда НЕ ТЕРЯЕТ ГОЛОВУ")).isEmpty();
    }

    @Test
    void parsesFullCardWithSpecsAndGallery() throws IOException {
        SupplierProduct card = source.parse("https://hanskonner.ru/?product=HSG9675");

        assertThat(card.site()).isEqualTo("hanskonner.ru");
        assertThat(card.url()).isEqualTo("https://hanskonner.ru/?product=HSG9675");
        assertThat(card.sku()).isEqualTo("HSG9675");
        assertThat(card.price()).isEqualByComparingTo("6590");
        assertThat(card.breadcrumbs()).containsExactly("Электроинструмент", "Краскопульты электрические");
        assertThat(card.specs()).extracting(RawSpec::value).contains("1200");
        assertThat(card.imageUrls()).contains(
                "https://hanskonner.ru/assets/price-images/HSG9675.jpg",
                "https://cdn.example/hsg9675-feed.jpg");
        assertThat(card.description()).contains("<p>Универсальный электрический краскопульт.<br>Вторая строка");
    }

    @Test
    void parsesFeedOnlySturmCard() throws IOException {
        SupplierProduct card = source.parse("https://hanskonner.ru/?product=FSP-12-3%20rus");

        assertThat(card.sku()).isEqualTo("FSP-12-3 rus");
        assertThat(card.price()).isEqualByComparingTo("423");
        assertThat(card.specs()).isEmpty();
        assertThat(card.imageUrls()).containsExactly("https://cdn.example/fsp-12-3.jpg");
        assertThat(card.description()).isNull();
    }

    @Test
    void zeroPriceBecomesMissingPrice() throws IOException {
        SupplierProduct card = source.parse("https://hanskonner.ru/?product=HZERO");

        assertThat(card.price()).isNull();
    }

    @Test
    void missingOrUnknownSkuIsNotFound() {
        assertThatThrownBy(() -> source.parse("https://hanskonner.ru/catalog/item/"))
                .isInstanceOf(SupplierHttpException.class)
                .satisfies(e -> assertThat(((SupplierHttpException) e).status()).isEqualTo(404));
        assertThatThrownBy(() -> source.parse("https://hanskonner.ru/?product=NOPE"))
                .isInstanceOf(SupplierHttpException.class)
                .hasMessageContaining("NOPE");
    }
}
