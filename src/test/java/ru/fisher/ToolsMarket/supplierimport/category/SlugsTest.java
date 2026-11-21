package ru.fisher.ToolsMarket.supplierimport.category;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SlugsTest {

    @Test
    void transliteratesLikeExistingCategoryTitles() {
        assertThat(Slugs.of("Прочий инструмент")).isEqualTo("prochiy_instrument");
        assertThat(Slugs.of("Прочие")).isEqualTo("prochie");
        assertThat(Slugs.of("Прочий крепежный инструмент")).isEqualTo("prochiy_krepezhnyy_instrument");
    }

    @Test
    void replacesSeparatorsAndDropsOtherSymbols() {
        assertThat(Slugs.of("Дрели-шуруповёрты (сетевые)")).isEqualTo("dreli_shurupovyorty_setevye");
        assertThat(Slugs.of("  Тест // 2-х тактные ")).isEqualTo("test_2_kh_taktnye");
    }

    @Test
    void emptyInputGivesEmptySlug() {
        assertThat(Slugs.of(null)).isEmpty();
        assertThat(Slugs.of("!!!")).isEmpty();
    }

    @Test
    void capsLength() {
        assertThat(Slugs.of("ж".repeat(300)).length()).isLessThanOrEqualTo(200);
    }
}
