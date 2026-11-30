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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HoztorgrSourceTest {

    private final HoztorgrSource source = new HoztorgrSource(mock(PoliteHttpClient.class));

    @Test
    void parsesSearchCardsWithoutSku() {
        Document doc = Jsoup.parse("""
                <html><body>
                <div class="catalog-block__item">
                  <div class="catalog-block__info-title">
                    <a href="/catalog/sadovaya-tekhnika/shnek-250-mm-silach-1-24/"><span>Шнек 250 мм СИЛАЧ (1/24)</span></a>
                  </div>
                  <span class="price__new-val">3 453 ₽</span>
                  <meta itemprop="price" content="3453">
                </div>
                </body></html>
                """, HoztorgrSource.BASE_URL);

        List<SearchHit> hits = source.parseSearch(doc);

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).sku()).isNull();
        assertThat(hits.get(0).title()).isEqualTo("Шнек 250 мм СИЛАЧ (1/24)");
        assertThat(hits.get(0).url()).isEqualTo(
                "https://hoztorgr.ru/catalog/sadovaya-tekhnika/shnek-250-mm-silach-1-24/");
        assertThat(hits.get(0).price()).isEqualByComparingTo("3453");
    }

    @Test
    void parsesProductFromJsonLdAndDom() {
        Document doc = Jsoup.parse("""
                <html><body>
                <h1>Шнек 250 мм СИЛАЧ (1/24)</h1>
                <div class="article">Арт. <span class="js-replace-article" data-value="024000">024000</span></div>
                <div class="detail-block desc" id="desc">
                  <div class="content js-detail-description" itemprop="description">
                    Шнек почвенный для мотобуров.
                  </div>
                </div>
                <div class="detail-gallery">
                  <a href="/upload/iblock/1.jpg" data-fancybox="gallery" title="Шнек"><img src="1.jpg"></a>
                </div>
                <script type="application/ld+json">
                {
                  "@context": "https://schema.org",
                  "@type": "Product",
                  "name": "Шнек 250 мм СИЛАЧ (1/24)",
                  "sku": "024000",
                  "category": "Садовая техника и инструмент > Мотобуры > Комплектующие",
                  "image": ["https://cdn.hoztorgr.ru/main.jpg"],
                  "offers": {"@type": "Offer", "price": "3453", "priceCurrency": "RUB"},
                  "additionalProperty": [
                    {"@type": "PropertyValue", "name": "Бренд", "value": "СИЛАЧ"},
                    {"@type": "PropertyValue", "name": "Диаметр", "value": "250 мм"}
                  ]
                }
                </script>
                </body></html>
                """, HoztorgrSource.BASE_URL);

        SupplierProduct product = source.parseProduct(doc, "https://hoztorgr.ru/catalog/shnek/");

        assertThat(product.site()).isEqualTo("hoztorgr.ru");
        assertThat(product.url()).isEqualTo("https://hoztorgr.ru/catalog/shnek/");
        assertThat(product.name()).isEqualTo("Шнек 250 мм СИЛАЧ (1/24)");
        assertThat(product.sku()).isEqualTo("024000");
        assertThat(product.price()).isEqualByComparingTo("3453");
        assertThat(product.breadcrumbs()).containsExactly(
                "Садовая техника и инструмент", "Мотобуры", "Комплектующие");
        assertThat(product.specs()).containsExactly(
                new RawSpec("Бренд", "СИЛАЧ"),
                new RawSpec("Диаметр", "250 мм"));
        assertThat(product.imageUrls()).containsExactly(
                "https://hoztorgr.ru/upload/iblock/1.jpg",
                "https://cdn.hoztorgr.ru/main.jpg");
        assertThat(product.description()).contains("Шнек почвенный");
    }

    @Test
    void searchReadsSkuFromProductPageBecauseCardsHaveNoSku() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        String first = HoztorgrSource.BASE_URL + "/catalog/first/";
        String second = HoztorgrSource.BASE_URL + "/catalog/second/";
        when(http.get(HoztorgrSource.BASE_URL + "/catalog/?q=024000")).thenReturn(Jsoup.parse("""
                <div class="catalog-block__item">
                  <div class="catalog-block__info-title"><a href="/catalog/first/">Шнек 250 мм СИЛАЧ</a></div>
                </div>
                <div class="catalog-block__item">
                  <div class="catalog-block__info-title"><a href="/catalog/second/">Другой товар</a></div>
                </div>
                """, HoztorgrSource.BASE_URL));
        when(http.get(first)).thenReturn(Jsoup.parse("""
                <h1>Шнек 250 мм СИЛАЧ</h1>
                <div class="article"><span class="js-replace-article" data-value="OTHER">OTHER</span></div>
                """, HoztorgrSource.BASE_URL));
        when(http.get(second)).thenReturn(Jsoup.parse("""
                <h1>Шнек 250 мм СИЛАЧ</h1>
                <div class="article"><span class="js-replace-article" data-value="024000">024000</span></div>
                """, HoztorgrSource.BASE_URL));

        List<SearchHit> hits = new HoztorgrSource(http).search("024000");

        assertThat(hits).extracting(SearchHit::sku).containsExactly("OTHER", "024000");
        assertThat(hits.get(1).url()).isEqualTo(second);
    }

    @Test
    void searchChecksAtMostFiveProductPages() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        StringBuilder cards = new StringBuilder();
        for (int i = 1; i <= 6; i++) {
            cards.append("<div class=\"catalog-block__item\"><div class=\"catalog-block__info-title\"><a href=\"/catalog/")
                    .append(i).append("/\">Товар ").append(i).append("</a></div></div>\n");
        }
        when(http.get(anyString())).thenAnswer(invocation -> {
            String url = invocation.getArgument(0);
            if (url.contains("/catalog/?q=")) {
                return Jsoup.parse(cards.toString(), HoztorgrSource.BASE_URL);
            }
            return Jsoup.parse("<h1>Товар</h1><div class=\"article\"><span class=\"js-replace-article\" "
                    + "data-value=\"X\">X</span></div>", HoztorgrSource.BASE_URL);
        });

        new HoztorgrSource(http).search("test");

        verify(http, times(6)).get(anyString());
        verify(http, never()).get(HoztorgrSource.BASE_URL + "/catalog/6/");
    }

    @Test
    void searchEncodesSpacesForSiteQuery() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        when(http.get(anyString())).thenReturn(Jsoup.parse("<html></html>", HoztorgrSource.BASE_URL));

        new HoztorgrSource(http).search("Шнек 250 мм");

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(http).get(url.capture());
        assertThat(url.getValue()).contains("/catalog/?q=").doesNotContain(" ");
    }
}
