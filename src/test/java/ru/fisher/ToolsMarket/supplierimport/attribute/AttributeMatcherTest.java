package ru.fisher.ToolsMarket.supplierimport.attribute;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.models.Attribute;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AttributeMatcherTest {

    private static Attribute attr(long id, String name, String unit) {
        return Attribute.builder().id(id).name(name).unit(unit).build();
    }

    private static Long matchedId(List<Attribute> existing, String name, String unit) {
        return AttributeMatcher.find(existing, name, unit).map(Attribute::getId).orElse(null);
    }

    @Test
    void matchesNameAndUnitIgnoringCaseAndYo() {
        List<Attribute> existing = List.of(attr(1, "Масса нетто", "кг"), attr(2, "Цвет", null));

        assertThat(matchedId(existing, "МАССА  нетто", "КГ")).isEqualTo(1L);
        assertThat(matchedId(existing, "цвет", null)).isEqualTo(2L);
        assertThat(matchedId(List.of(attr(3, "Объём", "л")), "Объем", "л")).isEqualTo(3L);
    }

    @Test
    void matchesAttributeThatKeepsUnitInsideName() {
        assertThat(matchedId(List.of(attr(1, "Вес, кг", null)), "Вес", "кг")).isEqualTo(1L);
        assertThat(matchedId(List.of(attr(2, "Вес (кг)", null)), "Вес", "кг")).isEqualTo(2L);
    }

    @Test
    void matchesSameNameWhenOnlyOneSideHasUnit() {
        assertThat(matchedId(List.of(attr(1, "Вес", null)), "Вес", "кг")).isEqualTo(1L);
        assertThat(matchedId(List.of(attr(2, "Вес", "кг")), "Вес", null)).isEqualTo(2L);
    }

    @Test
    void matchesUnitWrittenInDifferentFormat() {
        List<Attribute> existing = List.of(
                attr(1, "Емкость аккумулятора", "А*ч"),
                attr(2, "Емкость аккумулятора", " (Ач)"),
                attr(3, "Уровень шума", " (дБ)"),
                attr(4, "Мощность", "(кВт)"),
                attr(5, "Зарядный ток", "(А)"));

        assertThat(matchedId(existing, "Емкость аккумулятора", "Ач")).isEqualTo(1L);
        assertThat(matchedId(List.of(attr(6, "Емкость аккумулятора", " (Ач)")),
                "Емкость аккумулятора", "А*ч")).isEqualTo(6L);
        assertThat(matchedId(existing, "Уровень шума", "дБ")).isEqualTo(3L);
        assertThat(matchedId(existing, "Мощность", "кВт")).isEqualTo(4L);
        assertThat(matchedId(existing, "Зарядный ток", "А")).isEqualTo(5L);
    }

    @Test
    void doesNotMatchSameNameWithDifferentUnits() {
        assertThat(matchedId(List.of(attr(1, "Мощность", "Вт")), "Мощность", "л.с.")).isNull();
        assertThat(matchedId(List.of(attr(2, "Габариты", "мм")), "Габариты", "см")).isNull();
    }

    @Test
    void prefersExactMatchOverLooserOne() {
        List<Attribute> existing = List.of(attr(1, "Вес", null), attr(2, "Вес", "кг"));

        assertThat(matchedId(existing, "Вес", "кг")).isEqualTo(2L);
    }

    @Test
    void returnsFirstWhenSeveralLooseMatchesExist() {
        List<Attribute> existing = List.of(attr(5, "Вес", null), attr(6, "Вес", null));

        assertThat(matchedId(existing, "Вес", "кг")).isEqualTo(5L);
    }

    @Test
    void noMatchForOtherNamesOrEmptyInput() {
        assertThat(matchedId(List.of(attr(1, "Вес", "кг")), "Длина", "мм")).isNull();
        assertThat(matchedId(List.of(), "Вес", "кг")).isNull();
        assertThat(matchedId(null, "Вес", "кг")).isNull();
        assertThat(matchedId(List.of(attr(1, "Вес", "кг")), " ", "кг")).isNull();
        assertThat(matchedId(List.of(attr(1, "Вес", "кг")), null, "кг")).isNull();
    }

    @Test
    void matchesCuratedSynonyms() {
        assertThat(matchedId(List.of(attr(1, "Max крутящего момента", null)),
                "Мах крутящего момента", null)).isEqualTo(1L);
        assertThat(matchedId(List.of(attr(2, "CEE 230V", null)),
                "CEE230V", null)).isEqualTo(2L);
        assertThat(matchedId(List.of(attr(3, "CEE230V", null)),
                "CEE 230V", null)).isEqualTo(3L);
    }

    @Test
    void matchesUnitAliasesAndEmbeddedUnitsWithSynonyms() {
        List<Attribute> existing = List.of(
                attr(1, "Объем двигателя", "см3"),
                attr(2, "Полная мощность", "кВА"),
                attr(3, "Габариты в упаковке (ДхШхВ, см)", null),
                attr(4, "Габариты в упаковке (ДхШхВ)", "см"),
                attr(5, "Объем двигателя, см 3", null));

        assertThat(matchedId(existing, "Объем двигателя", "см 3")).isEqualTo(1L);
        assertThat(matchedId(existing, "Полная мощность", "ква")).isEqualTo(2L);
        assertThat(matchedId(existing, "Габариты в упаковке (ДхШхВ)", "см")).isEqualTo(3L);
        assertThat(matchedId(existing, "Габариты в упаковке (ДхШхВ, см)", null)).isEqualTo(3L);
        assertThat(matchedId(existing, "Объем двигателя", "см³")).isEqualTo(1L);
        assertThat(matchedId(existing, "Объем двигателя", "см3")).isEqualTo(1L);
    }

    @Test
    void matchesUnitAliasesInDifferentFormatting() {
        assertThat(matchedId(List.of(attr(1, "Мощность", "кВт")), "Мощность", "квт")).isEqualTo(1L);
        assertThat(matchedId(List.of(attr(2, "Напряжение", "В")), "Напряжение", "в")).isEqualTo(2L);
        assertThat(matchedId(List.of(attr(3, "Емкость", "Ач")), "Емкость", "А*ч")).isEqualTo(3L);
    }
}
