package ru.fisher.ToolsMarket.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogPagingTest {

    @Test
    void defaultSizeIsTwenty() {
        assertThat(CatalogPaging.resolve(null, null)).isEqualTo(20);
    }

    @Test
    void validSizeParameterWinsOverCookie() {
        assertThat(CatalogPaging.resolve(40, "100")).isEqualTo(40);
    }

    @Test
    void validCookieUsedWhenParameterMissing() {
        assertThat(CatalogPaging.resolve(null, "60")).isEqualTo(60);
    }

    @Test
    void invalidParameterFallsBackToCookie() {
        assertThat(CatalogPaging.resolve(999, "40")).isEqualTo(40);
        assertThat(CatalogPaging.resolve(0, "40")).isEqualTo(40);
        assertThat(CatalogPaging.resolve(-20, "40")).isEqualTo(40);
    }

    @Test
    void invalidCookieFallsBackToDefault() {
        assertThat(CatalogPaging.resolve(null, "999")).isEqualTo(20);
        assertThat(CatalogPaging.resolve(null, "abc")).isEqualTo(20);
        assertThat(CatalogPaging.resolve(null, "")).isEqualTo(20);
    }

    @Test
    void allowedSizesAreExactWhitelist() {
        assertThat(CatalogPaging.isAllowed(20)).isTrue();
        assertThat(CatalogPaging.isAllowed(40)).isTrue();
        assertThat(CatalogPaging.isAllowed(60)).isTrue();
        assertThat(CatalogPaging.isAllowed(100)).isTrue();
        assertThat(CatalogPaging.isAllowed(12)).isFalse();
        assertThat(CatalogPaging.isAllowed(21)).isFalse();
        assertThat(CatalogPaging.isAllowed(null)).isFalse();
    }
}
