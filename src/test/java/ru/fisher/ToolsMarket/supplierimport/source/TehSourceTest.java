package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TehSourceTest {

    private static final String PRODUCT_URL =
            "https://teh-russia.ru/catalog/elektroinstrumenty/shlifmashiny/gravery_pryamoshlifovalnye_mashiny/3242/";

    private final TehSource source = new TehSource(mock(PoliteHttpClient.class));

    @Test
    void identifiesItselfAndRegistersInSources() {
        SupplierSources sources = new SupplierSources(List.of(source));

        assertThat(source.route()).isEqualTo(Route.TEH);
        assertThat(source.site()).isEqualTo("teh-russia.ru");
        assertThat(sources.siteNames()).contains("teh-russia.ru");
        assertThat(sources.forUrl(PRODUCT_URL)).containsSame(source);
        assertThat(sources.searchSources(Route.TEH)).containsExactly(source);
    }

    @Test
    void parsesSearchCardsWithoutSkuAndDropsSphraseId() {
        Document doc = Jsoup.parse("""
                <html><body>
                <div class="search-page-wrap">
                  <div class="items">
                    <div class="bordered rounded3 item">
                      <a href="/catalog/elektroinstrumenty/shlifmashiny/gravery_pryamoshlifovalnye_mashiny/3242/?sphrase_id=44609"
                         class="dark_link font_mlg title">гравер teh <b>tg250v</b> электроинструменты ;</a>
                    </div>
                  </div>
                </div>
                </body></html>
                """, TehSource.BASE_URL);

        List<SearchHit> hits = source.parseSearch(doc);

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).sku()).isNull();
        assertThat(hits.get(0).title()).isEqualTo("гравер teh tg250v электроинструменты");
        assertThat(hits.get(0).url()).isEqualTo(PRODUCT_URL);
        assertThat(hits.get(0).price()).isNull();
    }

    @Test
    void searchReadsSkuFromProductPageBecauseCardsHaveNoSku() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        String first = TehSource.BASE_URL + "/catalog/first/";
        String second = TehSource.BASE_URL + "/catalog/second/";
        when(http.get(TehSource.BASE_URL + "/search/?q=TG250V&spell=0")).thenReturn(Jsoup.parse("""
                <div class="search-page-wrap"><div class="items">
                  <div class="item"><a class="title" href="/catalog/first/?sphrase_id=1">гравер teh tg100</a></div>
                  <div class="item"><a class="title" href="/catalog/second/?sphrase_id=2">гравер teh tg250v</a></div>
                </div></div>
                """, TehSource.BASE_URL));
        when(http.get(first)).thenReturn(Jsoup.parse("""
                <h1>Гравер TEH TG100</h1>
                <div class="product-info-headnote__article"><span class="article__value">TG100</span></div>
                <meta itemprop="price" content="7000">
                """, TehSource.BASE_URL));
        when(http.get(second)).thenReturn(Jsoup.parse("""
                <h1>Гравер TEH TG250V</h1>
                <div class="product-info-headnote__article"><span class="article__value">TG250V</span></div>
                <meta itemprop="price" content="9490">
                """, TehSource.BASE_URL));

        List<SearchHit> hits = new TehSource(http).search("TG250V");

        assertThat(hits).extracting(SearchHit::sku).containsExactly("TG100", "TG250V");
        assertThat(hits).extracting(SearchHit::title)
                .containsExactly("Гравер TEH TG100", "Гравер TEH TG250V");
        assertThat(hits.get(1).url()).isEqualTo(second);
        assertThat(hits.get(1).price()).isEqualByComparingTo("9490");
    }

    @Test
    void searchChecksAtMostFiveProductPages() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        StringBuilder cards = new StringBuilder();
        for (int i = 1; i <= 6; i++) {
            cards.append("<div class=\"item\"><a class=\"title\" href=\"/catalog/")
                    .append(i).append("/\">Товар ").append(i).append("</a></div>\n");
        }
        when(http.get(anyString())).thenAnswer(invocation -> {
            String url = invocation.getArgument(0);
            if (url.contains("/search/?q=")) {
                return Jsoup.parse("<div class=\"search-page-wrap\"><div class=\"items\">"
                        + cards + "</div></div>", TehSource.BASE_URL);
            }
            return Jsoup.parse("<h1>Товар</h1><div class=\"product-info-headnote__article\">"
                    + "<span class=\"article__value\">X</span></div>", TehSource.BASE_URL);
        });

        new TehSource(http).search("test");

        verify(http, times(6)).get(anyString());
        verify(http, never()).get(TehSource.BASE_URL + "/catalog/6/");
    }

    @Test
    void searchEncodesSpacesAndDisablesSpellCorrection() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        when(http.get(anyString())).thenReturn(Jsoup.parse("<html></html>", TehSource.BASE_URL));

        new TehSource(http).search("Гравер TEH TG250V");

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(http).get(url.capture());
        assertThat(url.getValue())
                .contains("/search/?q=", "&spell=0", "%D0%93")
                .doesNotContain(" ");
    }

    @Test
    void parsesProductPageAndCanonicalUrl() {
        Document doc = Jsoup.parse("""
                <html><head>
                  <link rel="canonical" href="https://teh-russia.ru/catalog/elektroinstrumenty/shlifmashiny/gravery_pryamoshlifovalnye_mashiny/3242/">
                </head><body>
                <h1 id="pagetitle">Гравер TEH TG250V</h1>
                <div class="breadcrumbs">
                  <a href="/"><span class="breadcrumbs__item-name">Главная</span></a>
                  <a href="/catalog/"><span class="breadcrumbs__item-name">Каталог</span></a>
                  <a href="/catalog/elektroinstrumenty/"><span class="breadcrumbs__item-name">Электроинструменты</span></a>
                  <a href="/catalog/elektroinstrumenty/shlifmashiny/"><span class="breadcrumbs__item-name">Шлифмашины</span></a>
                  <a href="/catalog/elektroinstrumenty/shlifmashiny/gravery_pryamoshlifovalnye_mashiny/">
                    <span class="breadcrumbs__item-name">Граверы (прямошлифовальные машины)</span>
                  </a>
                  <span class="breadcrumbs__item"><span class="breadcrumbs__item-name">Гравер TEH TG250V</span></span>
                </div>
                <div class="product-info-headnote__article">
                  <span class="article__value">TG250V</span>
                </div>
                <meta itemprop="price" content="9490">
                <div id="desc">
                  <div class="detail-text-wrap" itemprop="description">
                    Гравер ТЕН TG250V для точных работ.
                  </div>
                </div>
                <div id="props">
                  <table class="props_list">
                    <tr itemprop="additionalProperty">
                      <td><span class="js-prop-title">Мощность, Вт</span></td>
                      <td><span class="js-prop-value">250</span></td>
                    </tr>
                    <tr itemprop="additionalProperty">
                      <td><span class="js-prop-title">Напряжение, В</span></td>
                      <td><span class="js-prop-value">220</span></td>
                    </tr>
                  </table>
                </div>
                <a class="detail-gallery-big__link" href="/upload/iblock/a.jpg"></a>
                <a class="detail-gallery-big__link" href="/upload/iblock/b.jpg"></a>
                </body></html>
                """, TehSource.BASE_URL);

        SupplierProduct product = source.parseProduct(doc, PRODUCT_URL + "#props");

        assertThat(product.site()).isEqualTo("teh-russia.ru");
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.name()).isEqualTo("Гравер TEH TG250V");
        assertThat(product.sku()).isEqualTo("TG250V");
        assertThat(product.price()).isEqualByComparingTo("9490");
        assertThat(product.breadcrumbs()).containsExactly(
                "Электроинструменты", "Шлифмашины", "Граверы (прямошлифовальные машины)");
        assertThat(product.specs()).containsExactly(
                new RawSpec("Мощность, Вт", "250"),
                new RawSpec("Напряжение, В", "220"));
        assertThat(product.imageUrls()).containsExactly(
                "https://teh-russia.ru/upload/iblock/a.jpg",
                "https://teh-russia.ru/upload/iblock/b.jpg");
        assertThat(product.description()).contains("Гравер ТЕН TG250V");
    }

    @Test
    void emptySearchGivesNoHits() {
        Document doc = Jsoup.parse("""
                <div class="search-page-wrap">
                  <div class="alert alert-danger">К сожалению, на ваш поисковый запрос ничего не найдено.</div>
                </div>
                """, TehSource.BASE_URL);

        assertThat(source.parseSearch(doc)).isEmpty();
    }
}
