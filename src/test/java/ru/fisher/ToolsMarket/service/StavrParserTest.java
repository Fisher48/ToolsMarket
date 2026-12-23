package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.dto.ParsedProductData;
import ru.fisher.ToolsMarket.supplierimport.source.RawSpec;
import ru.fisher.ToolsMarket.supplierimport.source.StavrSource;
import ru.fisher.ToolsMarket.supplierimport.source.SupplierProduct;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StavrParserTest {

    private final StavrParser parser = new StavrParser(new StavrSource(null));

    @Test
    void supportsOnlyItsOwnHost() {
        assertThat(parser.supports("https://stavr-tools.ru/catalog/setevye-dreli-2/drel-stavr-sed-650-10/")).isTrue();
        assertThat(parser.supports("https://www.stavr-tools.ru/catalog/")).isTrue();
        assertThat(parser.supports("https://stavr-tools.ru.evil.com/catalog/")).isFalse();
        assertThat(parser.supports("https://kraton.ru/catalog/")).isFalse();
        assertThat(parser.supports("not a url")).isFalse();
        assertThat(parser.supports(null)).isFalse();
    }

    @Test
    void mapsSupplierProductToParsedData() {
        SupplierProduct product = new SupplierProduct(
                "stavr-tools.ru",
                "https://stavr-tools.ru/catalog/item/",
                "Дрель безударная STAVR SED 650-10",
                "9030100440",
                new BigDecimal("3590"),
                List.of("Сетевые дрели STAVR"),
                List.of(new RawSpec("Мощность, Вт", "650")),
                List.of("https://stavr-tools.ru/upload/iblock/1.jpg", "https://stavr-tools.ru/upload/iblock/2.jpg"),
                "<p>Описание дрели</p>");

        ParsedProductData data = StavrParser.toParsedData(product);

        assertThat(data.getName()).isEqualTo("Дрель безударная STAVR SED 650-10");
        assertThat(data.getSku()).isEqualTo("9030100440");
        assertThat(data.getPrice()).isEqualByComparingTo("3590");
        assertThat(data.getShortDescription()).isEqualTo("Дрель безударная STAVR SED 650-10");
        assertThat(data.getDescription()).isEqualTo("<p>Описание дрели</p>");
        assertThat(data.getImageUrls()).containsExactly(
                "https://stavr-tools.ru/upload/iblock/1.jpg",
                "https://stavr-tools.ru/upload/iblock/2.jpg");
    }

    @Test
    void fillsDescriptionPlaceholderWhenEmpty() {
        SupplierProduct product = new SupplierProduct(
                "stavr-tools.ru", "https://stavr-tools.ru/catalog/item/", "Товар", "1",
                null, List.of(), List.of(), List.of(), null);

        ParsedProductData data = StavrParser.toParsedData(product);

        assertThat(data.getDescription()).isEqualTo("<p>Описание временно недоступно</p>");
        assertThat(data.getPrice()).isNull();
        assertThat(data.getImageUrls()).isEmpty();
    }

    @Test
    void routerPicksStavrParser() {
        ParserRouter router = new ParserRouter(List.of(parser, new KratonParser(null)));

        assertThat(router.getParser("https://stavr-tools.ru/catalog/item/")).isSameAs(parser);
    }
}
