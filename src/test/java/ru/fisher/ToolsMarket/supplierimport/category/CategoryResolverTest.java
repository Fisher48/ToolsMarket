package ru.fisher.ToolsMarket.supplierimport.category;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.model.CategoryProposal;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Дерево повторяет фрагмент реального каталога (id как в БД). */
class CategoryResolverTest {

    private static final long HAND_ROOT = 7;
    private static final long LOCKSMITH = 106;
    private static final long HAMMERS = 107;
    private static final long SLEDGES = 108;
    private static final long POWER_ROOT = 5;
    private static final long GENERATORS = 31;
    private static final long PETROL_GENERATORS = 33;
    private static final long PUMPS_ROOT = 13;
    private static final long GARDEN_ROOT = 3;
    private static final long TRIMMERS = 67;
    private static final long TRIMMER_ACCESSORIES = 176;
    private static final long HAND_GARDEN = 150;
    private static final long HAND_GARDEN_OTHER = 154;
    private static final long TRIMMER_ACCESSORIES_IN_HAND = 900;
    private static final long CORDLESS_ROOT = 12;
    private static final long CORDLESS_DRILLS = 1;
    private static final long CORDLESS_WRENCHES = 11;

    private final CategoryResolver resolver = new CategoryResolver();

    private static CategoryTree tree() {
        return new CategoryTree(List.of(
                new CategoryNode(HAND_ROOT, "Ручной инструмент", null, 0),
                new CategoryNode(LOCKSMITH, "Слесарный инструмент", HAND_ROOT, 0),
                new CategoryNode(HAMMERS, "Молотки", LOCKSMITH, 23),
                new CategoryNode(SLEDGES, "Кувалды", LOCKSMITH, 11),
                new CategoryNode(HAND_GARDEN, "Садовый инструмент", HAND_ROOT, 0),
                new CategoryNode(HAND_GARDEN_OTHER, "Прочий инструмент", HAND_ROOT, 0),
                new CategoryNode(POWER_ROOT, "Силовая техника", null, 0),
                new CategoryNode(GENERATORS, "Генераторы", POWER_ROOT, 6),
                new CategoryNode(PETROL_GENERATORS, "Бензиновые генераторы", GENERATORS, 18),
                new CategoryNode(PUMPS_ROOT, "Насосное оборудование", null, 0),
                new CategoryNode(GARDEN_ROOT, "Садовая техника", null, 0),
                new CategoryNode(TRIMMERS, "Триммеры", GARDEN_ROOT, 0),
                new CategoryNode(TRIMMER_ACCESSORIES, "Аксессуары для триммеров", TRIMMERS, 43),
                // Одноимённый лист в другой ветке: должен выбираться по совпадению предков.
                new CategoryNode(TRIMMER_ACCESSORIES_IN_HAND, "Аксессуары для триммеров", HAND_GARDEN, 0),
                new CategoryNode(CORDLESS_ROOT, "Аккумуляторный инструмент", null, 0),
                new CategoryNode(CORDLESS_DRILLS, "Аккумуляторные дрели/шуруповерты", CORDLESS_ROOT, 23),
                new CategoryNode(CORDLESS_WRENCHES, "Аккумуляторные гайковерты", CORDLESS_ROOT, 15)));
    }

    @Test
    void findsExistingLeafByLastCrumb() {
        CategoryResolution result = resolver.resolve(
                List.of("Ручной инструмент", "Слесарный инструмент", "Ручной ударный инструмент", "Молотки"), tree());

        assertThat(result.isExisting()).isTrue();
        assertThat(result.categoryId()).isEqualTo(HAMMERS);
    }

    @Test
    void matchesSingularAgainstPluralAndIgnoresCase() {
        assertThat(resolver.resolve(List.of("МОЛОТОК"), tree()).categoryId()).isEqualTo(HAMMERS);
    }

    @Test
    void fallsBackToEarlierLeafCrumbWhenLastIsUnknown() {
        CategoryResolution result = resolver.resolve(
                List.of("Ручной инструмент", "Слесарный инструмент", "Кувалды", "Кувалды с фиберглассовой ручкой"), tree());

        assertThat(result.categoryId()).isEqualTo(SLEDGES);
    }

    @Test
    void proposesNewLeafUnderDeepestKnownAncestor() {
        CategoryResolution result = resolver.resolve(
                List.of("Ручной инструмент", "Слесарный инструмент", "Зубила"), tree());

        assertThat(result.isProposal()).isTrue();
        assertThat(result.proposal()).isEqualTo(CategoryProposal.under(LOCKSMITH, "Зубила"));
    }

    @Test
    void proposesLeafUnderRootWhenOnlyRootIsKnown() {
        CategoryResolution result = resolver.resolve(List.of("Ручной инструмент", "Кусачки"), tree());

        assertThat(result.proposal()).isEqualTo(CategoryProposal.under(HAND_ROOT, "Кусачки"));
    }

    @Test
    void doesNotCreateSubcategoryUnderCategoryWithProducts() {
        CategoryResolution result = resolver.resolve(
                List.of("Силовая техника", "Генераторы", "Мини-генераторы"), tree());

        assertThat(result.isOther()).isTrue();
        assertThat(result.note()).contains("Генераторы").contains("товары");
    }

    @Test
    void emptyRootAcceptsNewLeaf() {
        CategoryResolution result = resolver.resolve(List.of("Насосное оборудование", "Насосы"), tree());

        assertThat(result.proposal()).isEqualTo(CategoryProposal.under(PUMPS_ROOT, "Насосы"));
    }

    @Test
    void proposesNewBranchWhenNothingMatches() {
        CategoryResolution result = resolver.resolve(List.of("Мебель", "Стеллажи"), tree());

        assertThat(result.proposal()).isEqualTo(CategoryProposal.newBranch("Мебель", "Стеллажи"));
    }

    @Test
    void singleUnknownCrumbGoesToOther() {
        assertThat(resolver.resolve(List.of("Мебель"), tree()).isOther()).isTrue();
    }

    @Test
    void crumbMatchingRootOrCategoryWithChildrenGoesToOther() {
        assertThat(resolver.resolve(List.of("Ручной инструмент"), tree()).isOther()).isTrue();
        assertThat(resolver.resolve(List.of("Ручной инструмент", "Слесарный инструмент"), tree()).isOther()).isTrue();
        assertThat(resolver.resolve(List.of("Силовая техника", "Генераторы"), tree()).isOther()).isTrue();
    }

    @Test
    void noCrumbsGoesToOther() {
        assertThat(resolver.resolve(List.of(), tree()).isOther()).isTrue();
        assertThat(resolver.resolve(null, tree()).isOther()).isTrue();
        assertThat(resolver.resolve(List.of(" ", ""), tree()).isOther()).isTrue();
    }

    @Test
    void sameNamedLeafIsChosenByMatchingAncestors() {
        CategoryResolution garden = resolver.resolve(
                List.of("Садовая техника", "Триммеры", "Аксессуары для триммеров"), tree());
        CategoryResolution hand = resolver.resolve(
                List.of("Ручной инструмент", "Садовый инструмент", "Аксессуары для триммеров"), tree());

        assertThat(garden.categoryId()).isEqualTo(TRIMMER_ACCESSORIES);
        assertThat(hand.categoryId()).isEqualTo(TRIMMER_ACCESSORIES_IN_HAND);
    }

    @Test
    void sameNamedLeafWithoutHintsPicksLowestId() {
        CategoryResolution result = resolver.resolve(List.of("Аксессуары для триммеров"), tree());

        assertThat(result.categoryId()).isEqualTo(TRIMMER_ACCESSORIES);
    }

    // ---------- Сопоставление по словам ----------

    @Test
    void crumbWithSubsetOfWordsMatchesExistingLeaf() {
        CategoryResolution result = resolver.resolve(
                List.of("Аккумуляторный инструмент", "Аккумуляторные шуруповёрты"), tree());

        assertThat(result.isExisting()).isTrue();
        assertThat(result.categoryId()).isEqualTo(CORDLESS_DRILLS);
    }

    @Test
    void exactNameStillWinsOverWordMatch() {
        assertThat(resolver.resolve(List.of("Аккумуляторные гайковерты"), tree()).categoryId())
                .isEqualTo(CORDLESS_WRENCHES);
    }

    @Test
    void differentModifierWordIsNotMatched() {
        CategoryResolution result = resolver.resolve(
                List.of("Аккумуляторный инструмент", "Аккумуляторные отвертки"), tree());

        assertThat(result.proposal()).isEqualTo(CategoryProposal.under(CORDLESS_ROOT, "Аккумуляторные отвертки"));
    }

    @Test
    void singleWordCrumbIsNeverMatchedByWords() {
        CategoryResolution result = resolver.resolve(
                List.of("Аккумуляторный инструмент", "Шуруповёрты"), tree());

        assertThat(result.proposal()).isEqualTo(CategoryProposal.under(CORDLESS_ROOT, "Шуруповёрты"));
    }
}
