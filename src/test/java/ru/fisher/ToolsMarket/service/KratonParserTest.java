package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.dto.ParsedProductData;
import ru.fisher.ToolsMarket.supplierimport.source.KratonSource;
import ru.fisher.ToolsMarket.supplierimport.source.RawSpec;
import ru.fisher.ToolsMarket.supplierimport.source.StavrSource;
import ru.fisher.ToolsMarket.supplierimport.source.SupplierProduct;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KratonParserTest {

    private final KratonParser parser = new KratonParser(new KratonSource(null, null));

    @Test
    void supportsOnlyItsOwnHost() {
        assertThat(parser.supports("https://kraton.ru/catalog/item/")).isTrue();
        assertThat(parser.supports("https://www.kraton.ru/catalog/item/")).isTrue();
        assertThat(parser.supports("https://kraton.ru.evil.com/catalog/")).isFalse();
        assertThat(parser.supports("https://stavr-tools.ru/catalog/")).isFalse();
        assertThat(parser.supports("не ссылка")).isFalse();
        assertThat(parser.supports(null)).isFalse();
    }

    @Test
    void mapsSupplierProductToParsedData() {
        SupplierProduct product = new SupplierProduct(
                "kraton.ru",
                "https://kraton.ru/catalog/item/",
                "Дрель алмазного бурения KRATON DSD 1800-120",
                "3 02 01 040",
                new BigDecimal("16764"),
                List.of("Инструмент"),
                List.of(new RawSpec("Мощность, Вт", "1500")),
                List.of("https://cdn.100del.ru/image_large.webp"),
                "<p>Назначение инструмента</p>");

        ParsedProductData data = KratonParser.toParsedData(product);

        assertThat(data.getName()).isEqualTo("Дрель алмазного бурения KRATON DSD 1800-120");
        assertThat(data.getSku()).isEqualTo("3 02 01 040");
        assertThat(data.getPrice()).isEqualByComparingTo("16764");
        assertThat(data.getShortDescription()).isEqualTo("Дрель алмазного бурения KRATON DSD 1800-120");
        assertThat(data.getDescription()).isEqualTo("<p>Назначение инструмента</p>");
        assertThat(data.getImageUrls()).containsExactly("https://cdn.100del.ru/image_large.webp");
    }

    @Test
    void fillsDescriptionPlaceholderWhenEmpty() {
        SupplierProduct product = new SupplierProduct(
                "kraton.ru", "https://kraton.ru/catalog/item/", "Товар", "1",
                null, List.of(), List.of(), List.of(), " ");

        ParsedProductData data = KratonParser.toParsedData(product);

        assertThat(data.getDescription()).isEqualTo("<p>Описание временно недоступно</p>");
        assertThat(data.getPrice()).isNull();
        assertThat(data.getImageUrls()).isEmpty();
    }

    @Test
    void routerPicksKratonParser() {
        ParserRouter router = new ParserRouter(List.of(new StavrParser(new StavrSource(null)), parser));

        assertThat(router.getParser("https://kraton.ru/catalog/item/")).isSameAs(parser);
    }

    @Test
    void routerRejectsUnsupportedUrl() {
        ParserRouter router = new ParserRouter(List.of(parser));

        assertThatThrownBy(() -> router.getParser("https://example.com/item"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
