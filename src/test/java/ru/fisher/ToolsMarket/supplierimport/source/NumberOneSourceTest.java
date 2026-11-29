package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NumberOneSourceTest {

    private final NumberOneSource source = new NumberOneSource(mock(PoliteHttpClient.class));

    @Test
    void parsesJsonLdProduct() {
        Document doc = Jsoup.parse("""
                <html><body>
                <script type="application/ld+json">
                {"@context":"https://schema.org","@type":"Product","name":"Дрель Number One",
                 "sku":"NO-123","description":"<p>Описание</p>","category":"Инструмент > Дрели",
                 "image":["https://numberone.tools/a.jpg","/b.jpg"],
                 "offers":{"@type":"Offer","price":"1234.50"}}
                </script>
                <h1>Запасное имя</h1>
                </body></html>
                """, NumberOneSource.BASE_URL);

        SupplierProduct product = source.parseProduct(doc, "https://numberone.tools/product/1");

        assertThat(product.site()).isEqualTo("numberone.tools");
        assertThat(product.name()).isEqualTo("Дрель Number One");
        assertThat(product.sku()).isEqualTo("NO-123");
        assertThat(product.price()).isEqualByComparingTo("1234.50");
        assertThat(product.breadcrumbs()).containsExactly("Инструмент", "Дрели");
        assertThat(product.imageUrls()).containsExactly(
                "https://numberone.tools/a.jpg", "https://numberone.tools/b.jpg");
        assertThat(product.description()).contains("Описание");
    }

    @Test
    void fallsBackToDomWhenJsonLdIsMissing() {
        Document doc = Jsoup.parse("""
                <html><body>
                <nav class="breadcrumb"><a href="/">Главная</a><a href="/catalog/">Каталог</a><a>Пилы</a></nav>
                <h1>Пила Number One</h1>
                <div class="ph-qr__sku-value">NO-777</div>
                <div class="ph-hero__price-value">2 500 ₽</div>
                <div class="ph-spec-row">
                  <span class="ph-spec-row__name">Мощность</span>
                  <span class="ph-spec-row__value">1800 Вт</span>
                </div>
                <div id="description"><p>DOM описание</p></div>
                <meta property="og:image" content="https://numberone.tools/c.jpg">
                </body></html>
                """, NumberOneSource.BASE_URL);

        SupplierProduct product = source.parseProduct(doc, "https://numberone.tools/product/2");

        assertThat(product.sku()).isEqualTo("NO-777");
        assertThat(product.price()).isEqualByComparingTo("2500");
        assertThat(product.breadcrumbs()).containsExactly("Пилы");
        assertThat(product.specs()).containsExactly(new RawSpec("Мощность", "1800 Вт"));
        assertThat(product.imageUrls()).containsExactly("https://numberone.tools/c.jpg");
        assertThat(product.description()).contains("DOM описание");
    }

    @Test
    void parsesImageObjectAndProtocolRelativeUrl() {
        Document doc = Jsoup.parse("""
                <html><body>
                <script type="application/ld+json">
                {"@type":"Product","name":"Пила Number One","image":{"@type":"ImageObject","url":"//cdn.numberone.tools/a.jpg"}}
                </script>
                </body></html>
                """, NumberOneSource.BASE_URL);

        SupplierProduct product = source.parseProduct(doc, "https://numberone.tools/product/3");

        assertThat(product.imageUrls()).containsExactly("https://cdn.numberone.tools/a.jpg");
    }

    @Test
    void parsesSearchCards() {
        Document doc = Jsoup.parse("""
                <div class="product-card">
                  <h3 class="product-card__title"><a href="/product/1">Пила Number One</a></h3>
                  <span class="product-card__sku">NO-777</span>
                  <span class="product-card__price">2 500 ₽</span>
                </div>
                """, NumberOneSource.BASE_URL);

        List<SearchHit> hits = source.parseSearch(doc);

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).sku()).isEqualTo("NO-777");
        assertThat(hits.get(0).price()).isEqualByComparingTo("2500");
    }

    @Test
    void searchDropsBracketGroupsFromQuery() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        when(http.get(anyString())).thenReturn(Jsoup.parse("<html></html>", NumberOneSource.BASE_URL));
        NumberOneSource source = new NumberOneSource(http);

        source.search("INDUSTRIAL Вибратор акк.NCEV20/30B2-1 (20V,3.0Ач,2АКБ) №1");

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(http).get(url.capture());
        assertThat(url.getValue()).doesNotContain("%28", "%29", "20V", "%E2%84%96").contains("INDUSTRIAL");
    }

    @Test
    void parseSearchStripsSeriesSuffixFromSku() {
        Document doc = Jsoup.parse("""
                <div class="product-card">
                  <h3 class="product-card__title"><a href="/product/1">Гайковерт</a></h3>
                  <span class="product-card__sku">арт. CIW50/4.0-IN-2B №1</span>
                </div>
                """, NumberOneSource.BASE_URL);

        assertThat(source.parseSearch(doc).get(0).sku()).isEqualTo("CIW50/4.0-IN-2B");
    }

    @Test
    void parseProductStripsSeriesSuffixFromSku() {
        Document doc = Jsoup.parse("""
                <html><body>
                <script type="application/ld+json">
                {"@type":"Product","name":"Гайковерт","sku":"CIW50/4.0-IN-2B №1"}
                </script>
                </body></html>
                """, NumberOneSource.BASE_URL);

        assertThat(source.parseProduct(doc, "https://numberone.tools/product/1").sku())
                .isEqualTo("CIW50/4.0-IN-2B");
    }
}
