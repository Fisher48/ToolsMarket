package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.models.Product;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityRowMatcherTest {

    private final AvailabilityRowMatcher matcher = new AvailabilityRowMatcher();

    private Product product(long id, String sku, String name) {
        return Product.builder().id(id).sku(sku).name(name).build();
    }

    @Test
    void skuMatchesAtStartCaseInsensitiveAndIgnoresNbsp() {
        Product product = product(1L, "ABC 123", "Дрель");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(product));

        AvailabilityRowMatcher.Resolution result =
                matcher.resolve("abc\u00A0123 Дрель аккумуляторная", index);

        assertThat(result.isMatched()).isTrue();
        assertThat(result.method()).isEqualTo(AvailabilityRowMatcher.MatchMethod.SKU);
        assertThat(result.product()).isSameAs(product);
    }

    @Test
    void skuMatchesWholeTextAndDoesNotMatchInMiddleOrWithoutBoundary() {
        Product product = product(1L, "DM720", "Двигатель");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(product));

        assertThat(matcher.resolve("dm720", index).product()).isSameAs(product);
        assertThat(matcher.resolve("Двигатель dm720", index).isMatched()).isFalse();
        assertThat(matcher.resolve("XDM720", index).isMatched()).isFalse();
    }

    @Test
    void longerSkuWinsWhenBothArePrefixes() {
        Product shortSku = product(1L, "ABC", "Короткий");
        Product longSku = product(2L, "ABC 123", "Длинный");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(shortSku, longSku));

        assertThat(matcher.resolve("ABC 123 пила", index).product()).isSameAs(longSku);
        assertThat(matcher.resolve("ABC 999 пила", index).product()).isSameAs(shortSku);
    }

    @Test
    void skuWithSeveralCandidatesIsAmbiguousWithoutNameFallback() {
        Product first = product(1L, "DUP-1", "Одинаковое имя");
        Product second = product(2L, "DUP-1", "Одинаковое имя");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(first, second));

        AvailabilityRowMatcher.Resolution result =
                matcher.resolve("DUP-1 Одинаковое имя", index);

        assertThat(result.isAmbiguous()).isTrue();
        assertThat(result.isMatched()).isFalse();
        assertThat(result.method()).isNull();
        assertThat(result.ambiguousMethod()).isEqualTo(AvailabilityRowMatcher.MatchMethod.SKU);
        assertThat(result.ambiguousCandidates()).containsExactly(first, second);
    }

    @Test
    void exactNameNormalizesCaseYoNumberSignAndPunctuation() {
        Product product = product(1L, "SKU-1", "Шуруповёрт 18В, № 2 (аккумуляторный)");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(product));

        AvailabilityRowMatcher.Resolution result =
                matcher.resolve("  ШУРУПОВЕРТ 18В № 2   АККУМУЛЯТОРНЫЙ  ", index);

        assertThat(result.isMatched()).isTrue();
        assertThat(result.method()).isEqualTo(AvailabilityRowMatcher.MatchMethod.NAME);
        assertThat(result.product()).isSameAs(product);
    }

    @Test
    void nameWithDetailsMatchesPrefixBeforeFirstOpeningParenthesis() {
        Product product = product(1L, "SKU-1", "Дрель-миксер BHM-1300S");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(product));

        AvailabilityRowMatcher.Resolution result = matcher.resolve(
                "Дрель-миксер BHM-1300S (1300 Вт, SDS+, кейс) (доп. комплект)", index);

        assertThat(result.isMatched()).isTrue();
        assertThat(result.method()).isEqualTo(AvailabilityRowMatcher.MatchMethod.BASE);
        assertThat(result.product()).isSameAs(product);
    }

    @Test
    void baseNameMatchesWhenBothSidesHaveDetailsAndExtraPackCode() {
        Product product = product(1L, "42231100",
                "Отвёртка Bohrer Комфорт PH 1х100 мм магнитная (сталь CrV)");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(product));

        AvailabilityRowMatcher.Resolution result = matcher.resolve(
                "Отвёртка Bohrer Комфорт PH 1х100 мм магнитная (сталь CrV) (240/12/1)", index);

        assertThat(result.isMatched()).isTrue();
        assertThat(result.method()).isEqualTo(AvailabilityRowMatcher.MatchMethod.BASE);
        assertThat(result.product()).isSameAs(product);
    }

    @Test
    void baseWithoutDigitIsNotUsedToAvoidChainFalseMatches() {
        Product chain = product(1L, "N1SC1,3-50-3/8-14",
                "Цепь для пил PRO+ в коробке (победит.зуб) N1SC1,3-50-3/8-14 №1");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(chain));

        AvailabilityRowMatcher.Resolution result = matcher.resolve(
                "N1SC1,3-56-3/8-16 Цепь для пил PRO+ в коробке (победит.зуб) N1SC1,3-50-3/8-14 №1",
                index);

        assertThat(result.isMatched()).isFalse();
        assertThat(result.isAmbiguous()).isFalse();
    }

    @Test
    void baseWithSeveralCandidatesIsAmbiguous() {
        Product first = product(1L, "B-1", "Коронка 22 мм (HSS)");
        Product second = product(2L, "B-2", "Коронка 22 мм (биметалл)");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(first, second));

        AvailabilityRowMatcher.Resolution result =
                matcher.resolve("Коронка 22 мм (сталь)", index);

        assertThat(result.isAmbiguous()).isTrue();
        assertThat(result.ambiguousMethod()).isEqualTo(AvailabilityRowMatcher.MatchMethod.BASE);
        assertThat(result.ambiguousCandidates()).containsExactly(first, second);
    }

    @Test
    void stavrModelMatchesExactCodeOnlyOnStavrSite() {
        Product stavr = Product.builder()
                .id(1L)
                .sku("123")
                .name("Дрель ударная 13 мм, БЗП, 750 Вт, STAVR SID 750-13Q")
                .sourceSite("stavr-tools.ru")
                .build();
        Product otherSite = Product.builder()
                .id(2L)
                .sku("456")
                .name("Дрель ударная STAVR SID 750-13Q")
                .sourceSite("other.ru")
                .build();
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(stavr, otherSite));

        AvailabilityRowMatcher.Resolution result = matcher.resolve(
                "Дрель ударная 750Вт, 13мм, Stavr SID 750-13Q, 2 режима", index);

        assertThat(result.isMatched()).isTrue();
        assertThat(result.method()).isEqualTo(AvailabilityRowMatcher.MatchMethod.MODEL);
        assertThat(result.product()).isSameAs(stavr);
    }

    @Test
    void stavrModelDoesNotMatchAccessoryForCode() {
        Product stavr = Product.builder()
                .id(1L)
                .sku("123")
                .name("Шуруповерт STAVR SID 16BL-160V-2K")
                .sourceSite("stavr-tools.ru")
                .build();
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(stavr));

        assertThat(matcher.resolve("Адаптер для SID 16BL-160V-2K, Stavr", index).isMatched()).isFalse();
        assertThat(matcher.resolve("Насадки для SID 16BL-160V-2K, Stavr", index).isMatched()).isFalse();
        assertThat(matcher.resolve("Запасной корпус для SID 16BL-160V-2K, Stavr", index).isMatched()).isFalse();
    }

    @Test
    void stavrModelAmbiguityIsProtected() {
        Product first = Product.builder().id(1L).sku("1").name("Модель STAVR SCW 18BL-165")
                .sourceSite("stavr-tools.ru").build();
        Product second = Product.builder().id(2L).sku("2").name("Модель STAVR SCW 18BL-165")
                .sourceSite("stavr-tools.ru").build();
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(first, second));

        AvailabilityRowMatcher.Resolution result =
                matcher.resolve("Пила дисковая аккум. Stavr SCW 18BL-165", index);

        assertThat(result.isAmbiguous()).isTrue();
        assertThat(result.ambiguousMethod()).isEqualTo(AvailabilityRowMatcher.MatchMethod.MODEL);
        assertThat(result.ambiguousCandidates()).containsExactly(first, second);
    }

    @Test
    void modelCodeExtractionHandlesCyrillicLookalikeAndSeparators() {
        assertThat(AvailabilityRowMatcher.extractModelCode("Stavr SBN 18Gа50")).isEqualTo("SBN18GA50");
        assertThat(AvailabilityRowMatcher.extractModelCode("Stavr SPW 200i")).isEqualTo("SPW200I");
        assertThat(AvailabilityRowMatcher.extractModelCode("Stavr SR 18BL-3SET")).isEqualTo("SR18BL3SET");
    }

    @Test
    void exactNameWithSeveralCandidatesIsAmbiguous() {
        Product first = product(1L, "SKU-1", "Триммер");
        Product second = product(2L, "SKU-2", "Триммер");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(first, second));

        AvailabilityRowMatcher.Resolution result = matcher.resolve("Триммер", index);

        assertThat(result.isAmbiguous()).isTrue();
        assertThat(result.ambiguousMethod()).isEqualTo(AvailabilityRowMatcher.MatchMethod.NAME);
        assertThat(result.ambiguousCandidates()).containsExactly(first, second);
    }

    @Test
    void substringAndFuzzyNamesDoNotMatch() {
        Product product = product(1L, "SKU-1", "Мотоблок бензиновый BR-302");
        AvailabilityRowMatcher.Index index = matcher.buildIndex(List.of(product));

        assertThat(matcher.resolve("Мотоблок бензиновый", index).isMatched()).isFalse();
        assertThat(matcher.resolve("Мотоблок бензиновый BR-302 без колес", index).isMatched()).isFalse();
        assertThat(matcher.resolve("", index).isMatched()).isFalse();
        assertThat(matcher.resolve(null, index).isMatched()).isFalse();
    }

    @Test
    void underscoreIsPreservedDuringNameNormalization() {
        assertThat(AvailabilityRowMatcher.normalizeName("Товар_1, модель")).isEqualTo("товар_1 модель");
        assertThat(AvailabilityRowMatcher.normalizeSku("  Abc\u00A0 123  ")).isEqualTo("abc 123");
    }
}
