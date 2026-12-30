package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.models.Product;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityCandidateFinderTest {

    private final AvailabilityCandidateFinder finder = new AvailabilityCandidateFinder();

    private Product product(long id, String name) {
        return Product.builder().id(id).name(name).build();
    }

    @Test
    void similarProductIsFoundForDifferentSize() {
        Product similar = product(1L,
                "Отвёртка Bohrer Комфорт PH 1х75 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)");
        Product unrelated = product(2L, "Молоток слесарный 500 г");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(similar, unrelated));

        List<AvailabilityCandidateFinder.ScoredCandidate> result = finder.findSimilar(
                "Отвёртка Bohrer Комфорт PH 1х100 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)",
                index);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).product()).isSameAs(similar);
        assertThat(result.get(0).scorePercent()).isGreaterThanOrEqualTo(80);
    }

    @Test
    void unrelatedProductIsNotSuggested() {
        Product product = product(1L, "Молоток слесарный 500 г");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(product));

        assertThat(finder.findSimilar("Отвёртка PH 1х100 мм", index)).isEmpty();
    }

    @Test
    void stopWordsAloneDoNotSuggest() {
        Product product = product(1L, "Дрель ударная 750 мм");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(product));

        assertThat(finder.findSimilar("Пила 750 мм", index)).isEmpty();
    }

    @Test
    void limitIsRespectedAndResultsOrderedByScore() {
        Product exact = product(1L, "Коронка биметаллическая Bohrer 22 мм (HSS) (блистер)");
        Product close = product(2L, "Коронка биметаллическая Bohrer 22 мм (HSS)");
        Product another = product(3L, "Коронка биметаллическая Bohrer 22 мм");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(another, close, exact));

        List<AvailabilityCandidateFinder.ScoredCandidate> result = finder.findSimilar(
                "Коронка биметаллическая Bohrer 22 мм (HSS) (блистер)", index, 2);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).scorePercent())
                .isGreaterThanOrEqualTo(result.get(1).scorePercent());
    }

    @Test
    void candidateWithDifferentDiameterIsExcluded() {
        Product wrong = product(1L, "Электрод графитовый Bohrer B46 RC d=2.5");
        Product right = product(2L, "Электрод графитовый Bohrer B46 RC d=3.0");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(wrong, right));

        List<AvailabilityCandidateFinder.ScoredCandidate> result = finder.findSimilar(
                "Электрод графитовый Bohrer B46 RC d=3.0", index);

        assertThat(result)
                .extracting(candidate -> candidate.product().getId())
                .containsExactly(2L);
    }

    @Test
    void candidateWithSameDiameterInDifferentFormatIsKept() {
        Product same = product(1L, "Электрод графитовый Bohrer B46 RC d=2,5");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(same));

        List<AvailabilityCandidateFinder.ScoredCandidate> result = finder.findSimilar(
                "Электрод графитовый Bohrer B46 RC d=2.5", index);

        assertThat(result)
                .extracting(candidate -> candidate.product().getId())
                .containsExactly(1L);
    }

    @Test
    void ambiguousDiameterDoesNotExcludeCandidate() {
        Product candidate = product(1L, "Электрод графитовый Bohrer B46 RC d=2.5");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(candidate));

        List<AvailabilityCandidateFinder.ScoredCandidate> result = finder.findSimilar(
                "Электрод графитовый Bohrer B46 RC Ø2,5-3,5", index);

        assertThat(result)
                .extracting(scored -> scored.product().getId())
                .containsExactly(1L);
    }

    @Test
    void diameterFilterIsAppliedBeforeLimit() {
        Product wrong = product(1L, "Электрод графитовый Bohrer B46 RC d=2.5");
        Product right = product(2L, "Электрод Bohrer B46 RC d=3.0");
        AvailabilityCandidateFinder.Index index = finder.buildIndex(List.of(wrong, right));

        List<AvailabilityCandidateFinder.ScoredCandidate> result = finder.findSimilar(
                "Электрод графитовый Bohrer B46 RC d=3.0", index, 1);

        assertThat(result)
                .extracting(candidate -> candidate.product().getId())
                .containsExactly(2L);
    }

    @Test
    void tokenizerDropsShortAndStopTokens() {
        Set<String> tokens = AvailabilityCandidateFinder.tokenize(
                "Отвёртка для Bohrer 1х100 мм, сталь CrV (240/12/1)");

        assertThat(tokens).contains("отвертка", "bohrer", "1х100", "crv");
        assertThat(tokens).doesNotContain("для", "мм", "сталь");
    }
}
