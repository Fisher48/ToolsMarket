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

class BraitSourceTest {

    private final BraitSource source = new BraitSource(mock(PoliteHttpClient.class));

    @Test
    void parsesCardWithoutPrice() {
        Document doc = Jsoup.parse("""
                <html><body>
                <ul class="breadcrumb">
                  <li><a href="/">Главная</a></li>
                  <li><a href="/catalog/">Каталог</a></li>
                  <li><a href="/catalog/vibro">Виброоборудование</a></li>
                </ul>
                <h1 class="h2">Вибронаконечник BRAIT 1.5 м</h1>
                <span class="fw500">Артикул:</span><span class="fw">21.06.101.069</span>
                <div id="tab-specification">
                  <table><tr><td>Длина</td><td>1.5 м</td></tr></table>
                </div>
                <div id="tab-description"><p>Описание с сайта</p></div>
                <ul class="thumbnails">
                  <li><a class="thumbnail" href="https://fdbrait.ru/image/a-180x180.jpg"><img src="a.jpg"></a></li>
                  <li><a class="thumbnail" href="https://fdbrait.ru/image/a.jpg"><img src="a.jpg"></a></li>
                </ul>
                </body></html>
                """, BraitSource.BASE_URL);

        SupplierProduct product = source.parseProduct(doc, "https://fdbrait.ru/product/1");

        assertThat(product.site()).isEqualTo("fdbrait.ru");
        assertThat(product.sku()).isEqualTo("21.06.101.069");
        assertThat(product.price()).isNull();
        assertThat(product.breadcrumbs()).containsExactly("Виброоборудование");
        assertThat(product.specs()).containsExactly(new RawSpec("Длина", "1.5 м"));
        assertThat(product.imageUrls()).containsExactly("https://fdbrait.ru/image/a.jpg");
        assertThat(product.description()).contains("Описание с сайта");
    }

    @Test
    void parsesSearchCards() {
        Document doc = Jsoup.parse("""
                <div class="product-layout product-grid">
                  <div class="product-thumb">
                    <h4><a href="/product/1" title="Вибронаконечник BRAIT">Вибронаконечник</a></h4>
                    <span class="product-thumb__sku">21.06.101.069</span>
                    <span class="price-new">1 234,50 ₽</span>
                  </div>
                </div>
                """, BraitSource.BASE_URL);

        List<SearchHit> hits = source.parseSearch(doc);

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).sku()).isEqualTo("21.06.101.069");
        assertThat(hits.get(0).title()).isEqualTo("Вибронаконечник BRAIT");
        assertThat(hits.get(0).price()).isEqualByComparingTo("1234.50");
    }

    @Test
    void parsesCurrentSearchCardMarkup() {
        Document doc = Jsoup.parse("""
                <div class="product-thumb bg-light h-100 overflow-hidden relative">
                  <div class="image">
                    <a href="https://fdbrait.ru/zapasnie-chasti/shneki/shnek-d-100-800">
                      <img alt="Шнек для грунта D-100/800 для мотобуров Brait" title="Шнек для грунта D-100/800">
                    </a>
                  </div>
                  <table class="table f-13 my-3">
                    <tbody>
                      <tr><td class="fw500 ps-0">Артикул</td><td>08.02.008.019</td></tr>
                      <tr><td class="fw500 ps-0">Количество на поддоне, шт</td><td>49</td></tr>
                    </tbody>
                  </table>
                </div>
                """, BraitSource.BASE_URL);

        List<SearchHit> hits = source.parseSearch(doc);

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).sku()).isEqualTo("08.02.008.019");
        assertThat(hits.get(0).title()).isEqualTo("Шнек для грунта D-100/800 для мотобуров Brait");
        assertThat(hits.get(0).url()).isEqualTo("https://fdbrait.ru/zapasnie-chasti/shneki/shnek-d-100-800");
    }

    @Test
    void redirectLoopReturnsNoHitsInsteadOfFailing() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        when(http.get(anyString())).thenThrow(new IOException(
                "Too many redirects occurred trying to load URL https://fdbrait.ru/index.php"));

        assertThat(new BraitSource(http).search("Шнек для грунта")).isEmpty();
    }

    @Test
    void searchEncodesSpacesAsPercent20() throws IOException {
        PoliteHttpClient http = mock(PoliteHttpClient.class);
        when(http.get(anyString())).thenReturn(Jsoup.parse("<html></html>", BraitSource.BASE_URL));

        new BraitSource(http).search("Шнек для грунта D-100/800");

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(http).get(url.capture());
        assertThat(url.getValue()).contains("%20", "D-100%2F800").doesNotContain("+");
    }
}
