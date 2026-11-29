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

    private static SupplierProduct product(String sku, String name, RawSpec... specs) {
        return new SupplierProduct("b2b.bohrer.ru", "https://b2b.bohrer.ru/catalog/" + sku + "/", name, sku,
                null, List.of(), List.of(specs), List.of(), null);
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

    @Test
    void coreNameRemovesAllBracketDetails() {
        assertThat(HitMatcher.coreName("Круг Bohrer лепестковый торцевой КЛТ1 Мастер 125х22 мм P60 "
                + "(прям.) (прокаленный оксид алюминия)"))
                .isEqualTo("Круг Bohrer лепестковый торцевой КЛТ1 Мастер 125х22 мм P60");
        assertThat(HitMatcher.coreName("Ключ разводной Bohrer 250 мм /10 (сталь CrV, никелевое покры"))
                .isEqualTo("Ключ разводной Bohrer 250 мм /10");
        assertThat(HitMatcher.coreName("Киянка Bohrer 450 г. (36/6/1)"))
                .isEqualTo("Киянка Bohrer 450 г.");
    }

    @Test
    void matchesRiveterSizeFromSpecsWhenTitleHasAnotherSize() {
        String listed = "Заклёпочник Bohrer 430 мм силовой (заклепки 3,2; 4,0; 4,8) "
                + "с удлиненными обрезиненными рукоятками (2";
        SupplierProduct card = product("47015430",
                "Заклёпочник Bohrer 430 мм силовой (заклепки 3,4, 4,0, 4,8) "
                        + "с удлиненными обрезиненными рукоятками",
                new RawSpec("Вид инструмента", "Силовой"),
                new RawSpec("Материал корпуса", "Сталь"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Размеры заклёпок", "3,2 мм; 4 мм; 4,8 мм"));

        assertThat(HitMatcher.matchByNameWithSpecs(listed, List.of(card))).containsExactly(card);
    }

    @Test
    void distinguishesCrVWithNickelFromSteel45() {
        String steelListed = "Ключ разводной Bohrer  250 мм / 10\" "
                + "(30 мм макс. расстояние между губками) (сталь 45) обрезиненная р";
        String crvListed = "Ключ разводной Bohrer 250 мм /10\" "
                + "(30 мм макс. расстояние между губками) (сталь CrV, никелевое покры";
        String steelTitle = "Ключ разводной Bohrer  250 мм / 10";
        String crvTitle = "Ключ разводной Bohrer 250 мм /10";
        SupplierProduct steel = product("48012125", steelTitle,
                new RawSpec("Материал корпуса", "Сталь 45"),
                new RawSpec("Максимальное раскрытие губок", "30 мм"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Материал рабочей части", "Сталь 45"));
        SupplierProduct crv = product("48012225", crvTitle,
                new RawSpec("Материал корпуса", "CrV"),
                new RawSpec("Покрытие", "Никелированное"),
                new RawSpec("Максимальное раскрытие губок", "30 мм"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Материал рабочей части", "CrV"));

        assertThat(HitMatcher.matchByNameWithSpecs(steelListed, List.of(steel, crv))).containsExactly(steel);
        assertThat(HitMatcher.matchByNameWithSpecs(crvListed, List.of(steel, crv))).containsExactly(crv);
    }

    @Test
    void matchesFlapDiscByCoreTokensWhenSoftDetailsAreMissingOnCard() {
        String listed = "Круг Bohrer лепестковый торцевой КЛТ1 (прям.) Мастер 125х22 мм  P60 "
                + "(прокаленный оксид алюминия) (20";
        String p24 = "Круг Bohrer лепестковый торцевой КЛТ1 (прям.) Мастер 125х22 мм P24 "
                + "(прокаленный оксид алюминия) Упаковка 10 шт.";
        String p40 = "Круг Bohrer лепестковый торцевой КЛТ1 (прям.) Мастер 125х22 мм  P40 "
                + "(прокаленный оксид алюминия) Упаковка 10 шт.";
        String p60 = "Круг Bohrer лепестковый торцевой КЛТ1 Мастер 125х22 мм  P60 Упаковка 10 шт.";
        SupplierProduct card24 = product("51212502", p24, new RawSpec("Зернистость", "P24"));
        SupplierProduct card40 = product("51212504", p40, new RawSpec("Зернистость", "P40"));
        SupplierProduct card60 = product("51212506", p60, new RawSpec("Зернистость", "P60"));

        assertThat(HitMatcher.matchByNameWithSpecs(listed, List.of(card24, card40))).isEmpty();
        assertThat(HitMatcher.matchByNameWithSpecs(HitMatcher.coreName(listed),
                List.of(card24, card40, card60))).containsExactly(card60);
    }

    @Test
    void matchesSegmentedBladeBySpecInsteadOfSiteTitle() {
        String listed = "Лезвия Bohrer для ножей сегментированные 18 х 0,5 мм "
                + "(сталь SK4) двойная заточка (10шт. в пластиково";
        SupplierProduct card = product("43118181",
                "Лезвия Bohrer для ножей с выдвижными лезвиями 18 х 0,5 мм "
                        + "(сталь SK4) двойная заточка (10шт. в пластиковой уп.)",
                new RawSpec("Вид инструмента", "Сегментированное лезвие"),
                new RawSpec("Заточка", "Двойная"),
                new RawSpec("Материал рабочей части", "SK4"),
                new RawSpec("Толщина лезвия", "0,5 мм"),
                new RawSpec("Ширина лезвия", "18 мм"));
        SupplierProduct other = product("5421018",
                "Лезвия для ножей MosTek сегментированные 18 х 0,5 мм (10шт.) (упаковка 10 шт)");

        assertThat(HitMatcher.matchByNameWithSpecs(listed, List.of(card, other))).containsExactly(card);
    }

    @Test
    void equalSpecCoverageIsNotGuessed() {
        String listed = "Верстак универсальный Stavr 1000 складной (большой)";
        String title = "Верстак универсальный Stavr 1000 складной";
        SupplierProduct size = product("S-1", title, new RawSpec("Размер", "Большой"));
        SupplierProduct dimension = product("S-2", title, new RawSpec("Габарит", "Большой"));

        assertThat(HitMatcher.matchByNameWithSpecs(listed, List.of(size, dimension))).isEmpty();
    }
}
