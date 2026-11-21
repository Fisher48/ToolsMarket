package ru.fisher.ToolsMarket.supplierimport.source;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HitMatcherTest {

    private static SearchHit hit(String sku, String title) {
        return new SearchHit(sku, title, "https://example.ru/" + sku, new BigDecimal("100"));
    }

    @Test
    void matchesSkuIgnoringCaseAndSeparators() {
        List<SearchHit> hits = List.of(hit("1010-02-FR0600", "Молоток"), hit("1010-02-FR0800", "Молоток 800"));

        assertThat(HitMatcher.match("1010-02-fr0600", List.of(), hits)).containsExactly(hits.get(0));
        assertThat(HitMatcher.match("1010 02 FR0600", List.of(), hits)).containsExactly(hits.get(0));
    }

    @Test
    void doesNotMatchSkuByPrefix() {
        List<SearchHit> hits = List.of(hit("1010-02-FR0600C", "Молоток"));

        assertThat(HitMatcher.match("1010-02-FR0600", List.of(), hits)).isEmpty();
    }

    @Test
    void ignoresModelsWhenSkuIsKnown() {
        List<SearchHit> hits = List.of(hit("ABC-1", "Дрель SID 750-13Q"));

        assertThat(HitMatcher.match("XYZ-9", List.of("SID 750-13Q"), hits)).isEmpty();
    }

    @Test
    void matchesModelInTitleWhenThereIsNoSku() {
        List<SearchHit> hits = List.of(
                hit("S-100", "Дрель ударная Stavr SID 750-13Q"),
                hit("S-200", "Дрель ударная Stavr SID 900-13Q"));

        assertThat(HitMatcher.match(null, List.of("SID 750-13Q"), hits)).containsExactly(hits.get(0));
    }

    @Test
    void returnsAllCandidatesWhenAmbiguous() {
        List<SearchHit> hits = List.of(hit("A-1", "Верстак ST 1000"), hit("A-2", "Верстак ST 1000 складной"));

        assertThat(HitMatcher.match(null, List.of("ST 1000"), hits)).hasSize(2);
    }

    @Test
    void returnsEmptyWithoutCriteriaOrHits() {
        List<SearchHit> hits = List.of(hit("A-1", "Верстак"));

        assertThat(HitMatcher.match(null, List.of(), hits)).isEmpty();
        assertThat(HitMatcher.match(" ", null, hits)).isEmpty();
        assertThat(HitMatcher.match("A-1", List.of(), List.of())).isEmpty();
        assertThat(HitMatcher.match("A-1", List.of(), null)).isEmpty();
    }
}
