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
        assertThat(result.method()).isEqualTo(AvailabilityRowMatcher.MatchMethod.NAME_WITH_DETAILS);
        assertThat(result.product()).isSameAs(product);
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
