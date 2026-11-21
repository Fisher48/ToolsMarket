package ru.fisher.ToolsMarket.supplierimport.category;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryNamesTest {

    @Test
    void singularAndPluralGiveSameKey() {
        assertThat(CategoryNames.key("Молоток")).isEqualTo(CategoryNames.key("Молотки"));
        assertThat(CategoryNames.key("Угловая шлифовальная машина"))
                .isEqualTo(CategoryNames.key("Угловые шлифовальные машины"));
        assertThat(CategoryNames.key("Перфоратор")).isEqualTo(CategoryNames.key("Перфораторы"));
    }

    @Test
    void ignoresCaseYoPunctuationAndSpaces() {
        assertThat(CategoryNames.key("  СВАРОЧНЫЕ   МАСКИ. ")).isEqualTo(CategoryNames.key("Сварочные маски"));
        assertThat(CategoryNames.key("Сетевые дрели-шуруповёрты")).isEqualTo(CategoryNames.key("сетевые дрели шуруповерты"));
    }

    @Test
    void differentWordsGiveDifferentKeys() {
        assertThat(CategoryNames.key("Дрели")).isNotEqualTo(CategoryNames.key("Перфораторы"));
        assertThat(CategoryNames.key("Ручной инструмент")).isNotEqualTo(CategoryNames.key("Садовый инструмент"));
    }

    @Test
    void nullAndBlankGiveEmptyKey() {
        assertThat(CategoryNames.key(null)).isEmpty();
        assertThat(CategoryNames.key("  ")).isEmpty();
    }
}
