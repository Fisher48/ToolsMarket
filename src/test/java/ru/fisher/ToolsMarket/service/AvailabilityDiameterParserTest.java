package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityDiameterParserTest {

    private void assertDiameter(String text, String expected) {
        BigDecimal actual = AvailabilityDiameterParser.parse(text).orElseThrow();
        assertThat(actual).isEqualByComparingTo(new BigDecimal(expected));
    }

    @Test
    void parsesMarkersFormatsAndSeparators() {
        assertDiameter("Электрод Bohrer B46 RC d=3.0", "3.0");
        assertDiameter("Электрод Bohrer B46 RC D: 2.5", "2.5");
        assertDiameter("B46 RC d=3, 8", "3.8");
        assertDiameter("Сверло д реза 4,5", "4.5");
        assertDiameter("Фреза ф реза 5,5", "5.5");
        assertDiameter("Сверло Ø8", "8");
        assertDiameter("Сверло ⌀ 10,5 мм", "10.5");
        assertDiameter("Сверло диам. 6", "6");
        assertDiameter("Коронка диаметр отверстия 22 мм", "22");
    }

    @Test
    void acceptsRepeatedSameDiameter() {
        assertDiameter("Диаметр 3,5 (d=3.50)", "3.5");
    }

    @Test
    void rejectsRangesListsAndConflictingDiameters() {
        assertThat(AvailabilityDiameterParser.parse("Сверло Ø14-30")).isEmpty();
        assertThat(AvailabilityDiameterParser.parse("Сверло Ø 14 – 30")).isEmpty();
        assertThat(AvailabilityDiameterParser.parse("Сверло d=19/22/29")).isEmpty();
        assertThat(AvailabilityDiameterParser.parse("Сверло d=3,5, 8")).isEmpty();
        assertThat(AvailabilityDiameterParser.parse("Сверло d=3 (диаметр 4)")).isEmpty();
    }

    @Test
    void ignoresTextWithoutDiameterOrNumber() {
        assertThat(AvailabilityDiameterParser.parse("Электрод B46 RC 3.0")).isEmpty();
        assertThat(AvailabilityDiameterParser.parse("Сверло Ø")).isEmpty();
        assertThat(AvailabilityDiameterParser.parse(null)).isEmpty();
        assertThat(AvailabilityDiameterParser.parse(" ")).isEmpty();
    }
}
