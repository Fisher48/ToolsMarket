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
    void doesNotMatchSameNameWithDifferentUnits() {
        assertThat(matchedId(List.of(attr(1, "Мощность", "Вт")), "Мощность", "л.с.")).isNull();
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
}
