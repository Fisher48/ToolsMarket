package ru.fisher.ToolsMarket.supplierimport.source;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Сопоставление позиций без артикула и модели по названию. */
class HitMatcherNameTest {

    private static final String LISTED =
            "Киянка Bohrer 450 г. рукоятка фибергласс с резиновым покрытием (круглый боек, белая резина) (36/6/1)";

    private static SearchHit hit(String sku, String title) {
        return new SearchHit(sku, title, "https://b2b.bohrer.ru/catalog/" + sku + "/", null);
    }

    @Test
    void stripsPackagingTail() {
        assertThat(HitMatcher.stripPackaging(LISTED))
                .isEqualTo("Киянка Bohrer 450 г. рукоятка фибергласс с резиновым покрытием (круглый боек, белая резина)");
        assertThat(HitMatcher.stripPackaging("Коронка Bohrer 19 мм (блистер) (108/27/1)"))
                .isEqualTo("Коронка Bohrer 19 мм (блистер)");
    }

    @Test
    void stripsSeveralPackagingTailsAndCutBracket() {
        assertThat(HitMatcher.stripPackaging("Сверло Bohrer 14 мм (300/75/1) (10)")).isEqualTo("Сверло Bohrer 14 мм");
        assertThat(HitMatcher.stripPackaging("Заклёпочник Bohrer 430 мм с рукоятками (2"))
                .isEqualTo("Заклёпочник Bohrer 430 мм с рукоятками");
    }

    @Test
    void keepsTextBracketsInTheMiddle() {
        assertThat(HitMatcher.stripPackaging("Круг (металл + нерж.) T41")).isEqualTo("Круг (металл + нерж.) T41");
    }

    @Test
    void exactTitleWinsOverLongerOne() {
        SearchHit plain = hit("1", "Киянка Bohrer 450 г. рукоятка фибергласс с резиновым покрытием");
        SearchHit white = hit("2", "Киянка Bohrer 450 г. рукоятка фибергласс с резиновым покрытием (круглый боек, белая резина)");

        assertThat(HitMatcher.matchByName(LISTED, List.of(plain, white))).containsExactly(white);
    }

    /** В списке бывают лишние уточнения, которых нет в названии карточки: сравниваем и в обратную сторону. */
    @Test
    void listedNameWithExtraDetailsMatchesShorterSiteTitle() {
        SearchHit plain = hit("1", "Киянка Bohrer 450 г. рукоятка фибергласс с резиновым покрытием");

        assertThat(HitMatcher.matchByName(LISTED, List.of(plain))).containsExactly(plain);
    }

    /** Обратное сравнение не должно срабатывать на слишком коротком названии карточки. */
    @Test
    void tooShortSiteTitleIsNotUsedForPrefixMatch() {
        assertThat(HitMatcher.matchByName(LISTED, List.of(hit("1", "Киянка")))).isEmpty();
    }

    /** На kraton диаметр пишут через «Ø», в списке — через «d»: ключи должны совпадать. */
    @Test
    void diameterSignAndLatinDGiveTheSameKey() {
        SearchHit hit = hit("1", "Бур Кратон SDS-plus S2 Ø10х1000 мм");

        assertThat(HitMatcher.matchByName("Бур Кратон SDS-plus S2 d10х1000 мм", List.of(hit))).containsExactly(hit);
        assertThat(HitMatcher.matchByName("Бур Кратон SDS-plus S2 d14х1000 мм", List.of(hit))).isEmpty();
    }

    @Test
    void takesSingleCardWhoseTitleExtendsTheListedName() {
        SearchHit hit = hit("1", "Круг Bohrer отрезной Мастер 125х0,8х22,2 мм (металл + нерж.) T41 A60R-BF Упаковка 5 шт.");

        assertThat(HitMatcher.matchByName(
                "Круг Bohrer отрезной Мастер 125х0,8х22,2 мм (металл + нерж.) T41 A60R-BF (400/100/5)",
                List.of(hit))).containsExactly(hit);
    }

    @Test
    void severalLongerCardsAreNotGuessed() {
        SearchHit a = hit("1", "Сверло Bohrer перовое по дереву 14 х 152 мм (в блистере) красное");
        SearchHit b = hit("2", "Сверло Bohrer перовое по дереву 14 х 152 мм (в блистере) синее");

        assertThat(HitMatcher.matchByName("Сверло Bohrer перовое по дереву 14 х 152 мм (в блистере) (300/75/1)",
                List.of(a, b))).isEmpty();
    }

    @Test
    void differentSizeIsNotMatched() {
        SearchHit other = hit("1", "Сверло Bohrer перовое по дереву 16 х 152 мм (в блистере)");

        assertThat(HitMatcher.matchByName("Сверло Bohrer перовое по дереву 14 х 152 мм (в блистере) (300/75/1)",
                List.of(other))).isEmpty();
    }

    @Test
    void latinDiameterBecomesDiameterSignForSearch() {
        assertThat(HitMatcher.withDiameterSign("Бур Кратон SDS-plus S2 d14х600 мм"))
                .isEqualTo("Бур Кратон SDS-plus S2 Ø14х600 мм");
        assertThat(HitMatcher.withDiameterSign("Сверло по металлу Кратон d3,0 х 100 мм"))
                .isEqualTo("Сверло по металлу Кратон Ø3,0 х 100 мм");
        assertThat(HitMatcher.withDiameterSign("Коронка Bohrer 19 мм")).isEqualTo("Коронка Bohrer 19 мм");
    }

    @Test
    void shortNameIsNotUsable() {
        assertThat(HitMatcher.isUsableName("Молоток")).isFalse();
        assertThat(HitMatcher.isUsableName(null)).isFalse();
        assertThat(HitMatcher.matchByName("Молоток", List.of(hit("1", "Молоток слесарный")))).isEmpty();
        assertThat(HitMatcher.isUsableName(LISTED)).isTrue();
    }
}
