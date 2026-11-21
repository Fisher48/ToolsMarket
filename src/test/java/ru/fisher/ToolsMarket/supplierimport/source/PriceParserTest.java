package ru.fisher.ToolsMarket.supplierimport.source;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PriceParserTest {

    @Test
    void parsesRublePrices() {
        assertThat(PriceParser.parse("640 р.")).isEqualByComparingTo("640");
        assertThat(PriceParser.parse("  1 790 р. ")).isEqualByComparingTo("1790");
    }

    @Test
    void parsesThousandsSeparatedByNonBreakingSpace() {
        assertThat(PriceParser.parse("24\u00A0469 ₽/шт")).isEqualByComparingTo("24469");
    }

    @Test
    void parsesKopecks() {
        assertThat(PriceParser.parse("1 790,50")).isEqualByComparingTo("1790.50");
        assertThat(PriceParser.parse("640.00")).isEqualByComparingTo("640");
    }

    @Test
    void returnsNullWhenThereIsNoUsablePrice() {
        assertThat(PriceParser.parse(null)).isNull();
        assertThat(PriceParser.parse("")).isNull();
        assertThat(PriceParser.parse("по запросу")).isNull();
        assertThat(PriceParser.parse("0 р.")).isNull();
    }
}
