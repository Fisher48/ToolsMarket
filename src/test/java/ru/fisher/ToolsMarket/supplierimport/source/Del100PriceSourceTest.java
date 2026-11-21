package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Разбор страницы и ответа AJAX 100del.ru на сохранённых образцах: сеть не нужна. */
class Del100PriceSourceTest {

    private final Del100PriceSource source = new Del100PriceSource(null);

    private static String resource(String name) throws IOException {
        try (InputStream in = Del100PriceSourceTest.class.getResourceAsStream("/supplier-fixtures/100del/" + name)) {
            assertThat(in).as("fixture " + name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void takesIdOfMainProductNotOfSimilarOnes() throws IOException {
        Document doc = Jsoup.parse(resource("product.html"));

        assertThat(source.parseProductId(doc)).contains("584356");
    }

    @Test
    void pageWithoutPriceBoxGivesNoId() {
        assertThat(source.parseProductId(Jsoup.parse("<html><body><p>нет</p></body></html>"))).isEmpty();
    }

    @Test
    void readsCurrentPriceFromMeta() throws IOException {
        assertThat(source.parsePrice(resource("card-meta.json"), "584356")).hasValueSatisfying(
                price -> assertThat(price).isEqualByComparingTo("21900"));
    }

    @Test
    void zeroOrMissingPriceMeansNoPrice() throws IOException {
        assertThat(source.parsePrice("{\"data\":{\"items\":{\"1\":{\"currentPrice\":0}}}}", "1")).isEmpty();
        assertThat(source.parsePrice("{\"data\":{\"items\":{}}}", "1")).isEmpty();
        assertThat(source.parsePrice("{}", "1")).isEmpty();
    }

    @Test
    void acceptsOnlyDel100Hosts() {
        assertThat(Del100PriceSource.isDel100("https://100del.ru/catalog/x/")).isTrue();
        assertThat(Del100PriceSource.isDel100("https://www.100del.ru/catalog/x/")).isTrue();
        assertThat(Del100PriceSource.isDel100("https://evil.example/100del.ru/")).isFalse();
        assertThat(Del100PriceSource.isDel100("https://100del.ru.evil.example/")).isFalse();
        assertThat(Del100PriceSource.isDel100(null)).isFalse();
        assertThat(Del100PriceSource.isDel100("not a url")).isFalse();
    }
}
