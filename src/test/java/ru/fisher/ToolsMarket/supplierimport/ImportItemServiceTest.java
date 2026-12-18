package ru.fisher.ToolsMarket.supplierimport;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryProvisioner;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryResolution;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportItemRepository;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportJobRepository;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class ImportItemServiceTest {

    @Autowired
    private ImportItemService service;
    @Autowired
    private ImportJobRepository jobs;
    @Autowired
    private ImportItemRepository items;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private ProductRepository products;
    @Autowired
    private ProductLookup lookup;

    private Long jobId() {
        ImportJob job = new ImportJob();
        job.setFileName("test.xlsx");
        return jobs.save(job).getId();
    }

    private ImportItem item(Long jobId, int row, ImportItemStatus status, ImportDecision decision) {
        ImportItem item = new ImportItem();
        item.setJobId(jobId);
        item.setRowNum(row);
        item.setRawText("позиция " + row);
        item.setStatus(status);
        item.setDecision(decision);
        item.setProposedPrice(new BigDecimal("100.00"));
        item.setFinalPrice(new BigDecimal("100.00"));
        return items.save(item);
    }

    // ---------- Разбор цены ----------

    @Test
    void parsesPricesWithSpacesAndComma() {
        assertThat(ImportItemService.parsePrice("1 790,50")).isEqualByComparingTo("1790.50");
        assertThat(ImportItemService.parsePrice(" 640 ")).isEqualByComparingTo("640");
        assertThat(ImportItemService.parsePrice("24\u00A0469.9")).isEqualByComparingTo("24469.90");
    }

    @Test
    void blankPriceMeansNoChange() {
        assertThat(ImportItemService.parsePrice(null)).isNull();
        assertThat(ImportItemService.parsePrice("  ")).isNull();
    }

    @Test
    void rejectsBadPrices() {
        assertThatThrownBy(() -> ImportItemService.parsePrice("abc")).isInstanceOf(ImportValidationException.class);
        assertThatThrownBy(() -> ImportItemService.parsePrice("0")).isInstanceOf(ImportValidationException.class);
        assertThatThrownBy(() -> ImportItemService.parsePrice("-5")).isInstanceOf(ImportValidationException.class);
        assertThatThrownBy(() -> ImportItemService.parsePrice("10,123")).isInstanceOf(ImportValidationException.class);
        assertThatThrownBy(() -> ImportItemService.parsePrice("99999999999")).isInstanceOf(ImportValidationException.class);
    }

    // ---------- Действия ----------

    @Test
    void approveWithEditedPriceStoresPriceAndFlag() {
        Long job = jobId();
        ImportItem item = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEEDS_APPROVAL);

        service.act(job, item.getId(), "approve", "125,5");

        ImportItem reloaded = items.findById(item.getId()).orElseThrow();
        assertThat(reloaded.isApproved()).isTrue();
        assertThat(reloaded.isRejected()).isFalse();
        assertThat(reloaded.getFinalPrice()).isEqualByComparingTo("125.50");
    }

    @Test
    void approveWithoutAnyPriceIsRefused() {
        Long job = jobId();
        ImportItem item = item(job, 1, ImportItemStatus.FOUND, ImportDecision.MANUAL_PRICE);
        item.setFinalPrice(null);
        items.save(item);

        assertThatThrownBy(() -> service.act(job, item.getId(), "approve", ""))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("цену");
    }

    @Test
    void rejectAndResetToggleFlagsAndRestoreProposedPrice() {
        Long job = jobId();
        ImportItem item = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEEDS_APPROVAL);

        service.act(job, item.getId(), "approve", "999");
        service.act(job, item.getId(), "reject", null);
        ImportItem rejected = items.findById(item.getId()).orElseThrow();
        assertThat(rejected.isRejected()).isTrue();
        assertThat(rejected.isApproved()).isFalse();

        service.act(job, item.getId(), "reset", null);
        ImportItem reset = items.findById(item.getId()).orElseThrow();
        assertThat(reset.isRejected()).isFalse();
        assertThat(reset.getFinalPrice()).isEqualByComparingTo("100");
    }

    @Test
    void cannotChangeForeignAppliedOrNotFoundItems() {
        Long job = jobId();
        Long otherJob = jobId();
        ImportItem foreign = item(otherJob, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        ImportItem applied = item(job, 2, ImportItemStatus.FOUND, ImportDecision.NEW);
        applied.setAppliedAt(java.time.Instant.now());
        items.save(applied);
        ImportItem notFound = item(job, 3, ImportItemStatus.NOT_FOUND, null);

        assertThatThrownBy(() -> service.act(job, foreign.getId(), "approve", "1"))
                .isInstanceOf(ImportValidationException.class);
        assertThatThrownBy(() -> service.act(job, applied.getId(), "approve", "1"))
                .hasMessageContaining("уже применена");
        assertThatThrownBy(() -> service.act(job, notFound.getId(), "approve", "1"))
                .isInstanceOf(ImportValidationException.class);
        assertThatThrownBy(() -> service.act(job, foreign.getId() + 1000, "approve", "1"))
                .isInstanceOf(ImportValidationException.class);
    }

    @Test
    void unknownActionIsRefused() {
        Long job = jobId();
        ImportItem item = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);

        assertThatThrownBy(() -> service.act(job, item.getId(), "delete", null))
                .isInstanceOf(ImportValidationException.class);
    }

    // ---------- Ручная ссылка ----------

    @Test
    void linkSourceUrlRefusesBlankUrlAndActiveJob() {
        Long job = jobId();

        assertThatThrownBy(() -> service.linkSourceUrl(job, 1L, "  "))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("ссылку");
        assertThatThrownBy(() -> service.linkSourceUrl(job, 1L, "https://stavr-tools.ru/catalog/y/"))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("Дождитесь");
    }

    @Test
    void linkSourceUrlAcceptsErroredItem() {
        Long job = readyJobId();
        ImportItem error = item(job, 1, ImportItemStatus.ERROR, null);

        assertThatThrownBy(() -> service.linkSourceUrl(job, error.getId(), "https://example.com/catalog/x/"))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("сайта поставщика");
    }

    @Test
    void linkSourceUrlRefusesForeignAppliedAndSuitableItems() {
        Long job = readyJobId();
        Long otherJob = jobId();
        ImportItem found = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEEDS_APPROVAL);
        ImportItem applied = item(job, 2, ImportItemStatus.NOT_FOUND, null);
        applied.setAppliedAt(java.time.Instant.now());
        items.save(applied);
        ImportItem foreign = item(otherJob, 3, ImportItemStatus.NOT_FOUND, null);

        assertThatThrownBy(() -> service.linkSourceUrl(job, found.getId(), "https://stavr-tools.ru/catalog/y/"))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("Не найдено");
        assertThatThrownBy(() -> service.linkSourceUrl(job, applied.getId(), "https://stavr-tools.ru/catalog/y/"))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("уже применена");
        assertThatThrownBy(() -> service.linkSourceUrl(job, foreign.getId(), "https://stavr-tools.ru/catalog/y/"))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("не найдена");
    }

    /** Повторный импорт той же строки узнаёт товар по тексту — вместе с сохранённой ссылкой на карточку. */
    @Test
    void byRowTextFindsProductFromAppliedItem() {
        Product product = new Product();
        product.setSku("IMPORTTEST-ROW");
        product.setName("Тонкогубцы Кратон");
        product.setTitle("importtest-row");
        product.setPrice(new BigDecimal("450.00"));
        product.setSourceUrl("https://stavr-tools.ru/catalog/x/");
        product = products.saveAndFlush(product);

        String row = "Тонкогубцы Кратон Agressor Cr-V 150 мм";
        Long oldJob = readyJobId();
        ImportItem applied = item(oldJob, 1, ImportItemStatus.FOUND, ImportDecision.NEW_NEEDS_APPROVAL);
        applied.setRawText(row);
        applied.setProductId(product.getId());
        applied.setAppliedAt(java.time.Instant.now());
        items.saveAndFlush(applied);
        // Неприменённая позиция с тем же текстом товаром не считается.
        Long freshJob = readyJobId();
        ImportItem fresh = item(freshJob, 1, ImportItemStatus.NOT_FOUND, null);
        fresh.setRawText(row);
        items.saveAndFlush(fresh);

        assertThat(lookup.byRowText(row)).map(ProductLookup.Existing::id).contains(product.getId());
        assertThat(lookup.byRowText(row)).map(ProductLookup.Existing::sourceUrl)
                .contains("https://stavr-tools.ru/catalog/x/");
        assertThat(lookup.byRowText("другой текст")).isEmpty();
    }

    // ---------- Массовое утверждение ----------

    @Test
    void approveAllTouchesOnlyChosenDecisionWithPrice() {
        Long job = jobId();
        ImportItem target = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEEDS_APPROVAL);
        ImportItem otherDecision = item(job, 2, ImportItemStatus.FOUND, ImportDecision.NEW_NEEDS_APPROVAL);
        ImportItem noPrice = item(job, 3, ImportItemStatus.FOUND, ImportDecision.NEEDS_APPROVAL);
        noPrice.setFinalPrice(null);
        items.save(noPrice);
        ImportItem rejected = item(job, 4, ImportItemStatus.FOUND, ImportDecision.NEEDS_APPROVAL);
        rejected.setRejected(true);
        items.save(rejected);

        int count = service.approveAll(job, ImportDecision.NEEDS_APPROVAL);

        assertThat(count).isEqualTo(1);
        assertThat(items.findById(target.getId()).orElseThrow().isApproved()).isTrue();
        assertThat(items.findById(otherDecision.getId()).orElseThrow().isApproved()).isFalse();
        assertThat(items.findById(noPrice.getId()).orElseThrow().isApproved()).isFalse();
        assertThat(items.findById(rejected.getId()).orElseThrow().isApproved()).isFalse();
    }

    @Test
    void approveAllRefusesDecisionsThatAreSafeAlready() {
        Long job = jobId();

        assertThatThrownBy(() -> service.approveAll(job, ImportDecision.MANUAL_PRICE))
                .isInstanceOf(ImportValidationException.class);
        assertThatThrownBy(() -> service.approveAll(job, null)).isInstanceOf(ImportValidationException.class);
    }

    // ---------- Фильтры и сводка ----------

    @Test
    void pageFiltersByDecisionStatusAndJob() {
        Long job = jobId();
        Long other = jobId();
        item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        item(job, 2, ImportItemStatus.FOUND, ImportDecision.AUTO_UPDATE);
        item(job, 3, ImportItemStatus.NOT_FOUND, null);
        item(other, 1, ImportItemStatus.FOUND, ImportDecision.NEW);

        Page<ImportItem> all = service.page(job, new ImportItemService.ItemFilter(null, null, null), 0);
        Page<ImportItem> news = service.page(job, new ImportItemService.ItemFilter(ImportDecision.NEW, null, null), 0);
        Page<ImportItem> missing = service.page(job, new ImportItemService.ItemFilter(null, ImportItemStatus.NOT_FOUND, null), 0);

        assertThat(all.getTotalElements()).isEqualTo(3);
        assertThat(news.getContent()).extracting(ImportItem::getRowNum).containsExactly(1);
        assertThat(missing.getTotalElements()).isEqualTo(1);
    }

    @Test
    void summaryCountsStatusesDecisionsAndProposals() {
        Long job = jobId();
        ImportItem a = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        a.setCategoryProposal(CategoryProposal.newBranch("Мебель", "Стеллажи"));
        items.save(a);
        ImportItem b = item(job, 2, ImportItemStatus.FOUND, ImportDecision.NEW);
        b.setCategoryProposal(CategoryProposal.newBranch("Мебель", "Стеллажи"));
        items.save(b);
        item(job, 3, ImportItemStatus.ERROR, null);
        ImportItem missing1 = item(job, 4, ImportItemStatus.NOT_FOUND, null);
        missing1.setMessage("Товар не найден на сайтах поставщиков");
        items.save(missing1);
        ImportItem missing2 = item(job, 5, ImportItemStatus.NOT_FOUND, null);
        missing2.setMessage("Товар не найден на сайтах поставщиков");
        items.save(missing2);
        ImportItem missing3 = item(job, 6, ImportItemStatus.NOT_FOUND, null);
        missing3.setMessage("В строке нет артикула и модели, искать нечем");
        items.save(missing3);

        ImportItemService.JobSummary summary = service.summary(job);

        assertThat(summary.byStatus()).containsEntry(ImportItemStatus.FOUND, 2L).containsEntry(ImportItemStatus.ERROR, 1L);
        assertThat(summary.byDecision()).containsEntry(ImportDecision.NEW, 2L);
        assertThat(summary.proposals()).hasSize(1);
        assertThat(summary.proposals().get(0).count()).isEqualTo(2);
        assertThat(summary.proposals().get(0).parentName()).contains("Мебель");
        assertThat(summary.proposals().get(0).items())
                .extracting(ImportItemService.ProposalItem::rowNum)
                .containsExactly(1, 2);
        assertThat(summary.proposals().get(0).items())
                .extracting(ImportItemService.ProposalItem::name)
                .containsExactly("позиция 1", "позиция 2");
        assertThat(summary.proposals().get(0).items().get(0).price()).isEqualByComparingTo("100.00");
        assertThat(summary.notFoundReasons()).extracting(ImportItemService.ReasonCount::reason).containsExactly(
                "Товар не найден на сайтах поставщиков", "В строке нет артикула и модели, искать нечем");
        assertThat(summary.notFoundReasons().get(0).count()).isEqualTo(2);
    }

    // ---------- Ручной выбор существующей категории ----------

    @Test
    void categoryOptionsListsOnlyPlaceableLeavesWithFullPath() {
        Category root = category("Импорттест выбор", "importtest_pick_root", null);
        Category leaf = category("Импорттест лист", "importtest_pick_leaf", root);
        Category branch = category("Импорттест ветка", "importtest_pick_branch", root);
        Category nested = category("Импорттест вложенный", "importtest_pick_nested", branch);

        List<ImportItemService.CategoryOption> options = service.categoryOptions();
        List<Long> ids = options.stream().map(ImportItemService.CategoryOption::id).toList();

        assertThat(ids).contains(leaf.getId(), nested.getId()).doesNotContain(root.getId(), branch.getId());
        assertThat(options).filteredOn(o -> o.id().equals(leaf.getId())).singleElement()
                .extracting(ImportItemService.CategoryOption::label)
                .isEqualTo("Импорттест выбор / Импорттест лист");
        assertThat(options).filteredOn(o -> o.id().equals(nested.getId())).singleElement()
                .extracting(ImportItemService.CategoryOption::label)
                .isEqualTo("Импорттест выбор / Импорттест ветка / Импорттест вложенный");
    }

    @Test
    void proposalParentOptionsIncludesAnyCategoryWithoutProductsExceptOther() {
        Category root = category("Импорттест родитель", "importtest_parent_root", null);
        Category branch = category("Импорттест ветка", "importtest_parent_branch", root);
        Category nested = category("Импорттест вложенная", "importtest_parent_nested", branch);
        Category occupied = category("Импорттест занятая", "importtest_parent_occupied", root);
        Category other = otherCategory();
        Product product = new Product();
        product.setSku("IMPORTTEST-PARENT-P1");
        product.setName("Занятая категория");
        product.setTitle("importtest-parent-p1");
        product.setPrice(BigDecimal.ONE);
        product.getCategories().add(occupied);
        products.saveAndFlush(product);

        List<ImportItemService.CategoryOption> options = service.proposalParentOptions();
        List<Long> ids = options.stream().map(ImportItemService.CategoryOption::id).toList();

        assertThat(ids).contains(root.getId(), branch.getId(), nested.getId())
                .doesNotContain(occupied.getId(), other.getId());
        assertThat(options).filteredOn(o -> o.id().equals(branch.getId())).singleElement()
                .extracting(ImportItemService.CategoryOption::label)
                .isEqualTo("Импорттест родитель / Импорттест ветка");
    }

    @Test
    void acceptProposalMovesGroupUnderSelectedParentAndHidesIt() {
        Category target = category("Импорттест новый родитель", "importtest_accept_parent", null);
        CategoryProposal proposal = CategoryProposal.newBranch("Старый корень", "Новая группа");
        CategoryProposal otherProposal = CategoryProposal.under(106L, "Другая группа");
        Long job = readyJobId();
        ImportItem first = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        first.setCategoryProposal(proposal);
        items.save(first);
        ImportItem second = item(job, 2, ImportItemStatus.FOUND, ImportDecision.NEW);
        second.setCategoryProposal(proposal);
        items.save(second);
        ImportItem other = item(job, 3, ImportItemStatus.FOUND, ImportDecision.NEW);
        other.setCategoryProposal(otherProposal);
        items.save(other);

        int count = service.acceptProposal(job, proposal, target.getId());

        assertThat(count).isEqualTo(2);
        for (ImportItem saved : List.of(items.findById(first.getId()).orElseThrow(),
                items.findById(second.getId()).orElseThrow())) {
            CategoryProposal accepted = saved.getCategoryProposal();
            assertThat(accepted.accepted()).isTrue();
            assertThat(accepted.parentId()).isEqualTo(target.getId());
            assertThat(accepted.name()).isEqualTo("Новая группа");
            assertThat(accepted.newRootName()).isNull();
        }
        ImportItemService.JobSummary summary = service.summary(job);
        assertThat(summary.proposals()).hasSize(1);
        assertThat(summary.proposals().get(0).proposal()).isEqualTo(otherProposal);
    }

    @Test
    void acceptProposalWithoutParentKeepsProposalAndHidesIt() {
        CategoryProposal proposal = CategoryProposal.newBranch("Новый корень", "Новая группа");
        Long job = readyJobId();
        ImportItem item = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        item.setCategoryProposal(proposal);
        items.save(item);

        int count = service.acceptProposal(job, proposal, null);

        assertThat(count).isEqualTo(1);
        CategoryProposal accepted = items.findById(item.getId()).orElseThrow().getCategoryProposal();
        assertThat(accepted.accepted()).isTrue();
        assertThat(accepted).isEqualTo(new CategoryProposal(null, "Новая группа", "Новый корень", true));
        assertThat(service.summary(job).proposals()).isEmpty();
    }

    @Test
    void acceptProposalRejectsActiveJobOccupiedOtherAndUnknownParent() {
        Category occupied = category("Импорттест занятый родитель", "importtest_accept_occupied", null);
        Product product = new Product();
        product.setSku("IMPORTTEST-ACCEPT-P1");
        product.setName("Занятая категория");
        product.setTitle("importtest-accept-p1");
        product.setPrice(BigDecimal.ONE);
        product.getCategories().add(occupied);
        products.saveAndFlush(product);
        Category other = otherCategory();
        CategoryProposal proposal = CategoryProposal.under(106L, "Новая");

        assertThatThrownBy(() -> service.acceptProposal(jobId(), proposal, null))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("Дождитесь");

        Long ready = readyJobId();
        assertThatThrownBy(() -> service.acceptProposal(ready, proposal, occupied.getId()))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("уже есть товары");
        assertThatThrownBy(() -> service.acceptProposal(ready, proposal, other.getId()))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("Прочие");
        assertThatThrownBy(() -> service.acceptProposal(ready, proposal, Long.MAX_VALUE))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("не найдена");
    }

    @Test
    void assignProposalCategoryReplacesProposalForWholeGroup() {
        Category root = category("Импорттест группы", "importtest_group_root", null);
        Category leaf = category("Импорттест выбранный лист", "importtest_group_leaf", root);
        CategoryProposal proposal = CategoryProposal.under(root.getId(), "Новая группа");
        CategoryProposal otherProposal = CategoryProposal.under(root.getId(), "Другая группа");
        Long job = readyJobId();
        ImportItem first = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        first.setCategoryProposal(proposal);
        items.save(first);
        ImportItem second = item(job, 2, ImportItemStatus.FOUND, ImportDecision.NEW);
        second.setCategoryProposal(proposal);
        items.save(second);
        ImportItem other = item(job, 3, ImportItemStatus.FOUND, ImportDecision.NEW);
        other.setCategoryProposal(otherProposal);
        items.save(other);

        int count = service.assignProposalCategory(job, proposal, leaf.getId());

        assertThat(count).isEqualTo(2);
        for (ImportItem saved : List.of(items.findById(first.getId()).orElseThrow(),
                items.findById(second.getId()).orElseThrow())) {
            assertThat(saved.getCategoryId()).isEqualTo(leaf.getId());
            assertThat(saved.getCategoryProposal()).isNull();
        }
        ImportItem untouched = items.findById(other.getId()).orElseThrow();
        assertThat(untouched.getCategoryId()).isNull();
        assertThat(untouched.getCategoryProposal()).isEqualTo(otherProposal);
    }

    @Test
    void assignProposalCategoryRejectsActiveJobNonLeafAndUnknownCategory() {
        Category root = category("Импорттест запрет", "importtest_forbid_root", null);
        CategoryProposal proposal = CategoryProposal.under(root.getId(), "Новая");
        Long active = jobId();

        assertThatThrownBy(() -> service.assignProposalCategory(active, proposal, root.getId()))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("Дождитесь");

        Long ready = readyJobId();
        assertThatThrownBy(() -> service.assignProposalCategory(ready, proposal, root.getId()))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("лист");
        assertThatThrownBy(() -> service.assignProposalCategory(ready, proposal, Long.MAX_VALUE))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("не найдена");
    }

    private Category category(String name, String title, Category parent) {
        Category category = new Category();
        category.setName(name);
        category.setTitle(title);
        category.setParent(parent);
        return categories.save(category);
    }

    private Category otherCategory() {
        return categories.findByTitle(CategoryProvisioner.OTHER_TITLE)
                .orElseGet(() -> category("Прочие", CategoryProvisioner.OTHER_TITLE, null));
    }

    // ---------- Пересчёт категорий ----------

    private Long readyJobId() {
        ImportJob job = new ImportJob();
        job.setFileName("test.xlsx");
        job.setStatus(ImportJobStatus.READY);
        return jobs.save(job).getId();
    }

    @Test
    void recategorizeMovesNewItemsToExistingLeafAndDropsStaleProposal() {
        Category root = new Category();
        root.setName("Импорттест аккумуляторный инструмент");
        root.setTitle("importtest_cordless");
        root = categories.save(root);
        Category leaf = new Category();
        leaf.setName("Импорттест аккумуляторные дрели/шуруповерты");
        leaf.setTitle("importtest_cordless_drills");
        leaf.setParent(root);
        leaf = categories.save(leaf);

        Long job = readyJobId();
        ImportItem fresh = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        fresh.setBreadcrumbs(List.of("Импорттест аккумуляторные шуруповёрты"));
        fresh.setCategoryProposal(CategoryProposal.newBranch("Импорттест аккумуляторные шуруповёрты", "Импорттест аккумуляторные шуруповёрты"));
        fresh.setMessage("Цена с неофициального сайта x; Нет хлебных крошек" + CategoryResolution.OTHER_SUFFIX);
        items.save(fresh);
        ImportItem existing = item(job, 2, ImportItemStatus.FOUND, ImportDecision.AUTO_UPDATE);
        Product product = new Product();
        product.setSku("IMPORTTEST-R1");
        product.setName("Существующий товар");
        product.setTitle("importtest-r1");
        product.setPrice(BigDecimal.TEN);
        existing.setProductId(products.saveAndFlush(product).getId());
        existing.setBreadcrumbs(List.of("Импорттест аккумуляторные шуруповёрты"));
        items.save(existing);

        int changed = service.recategorize(job);

        assertThat(changed).isEqualTo(1);
        ImportItem reloaded = items.findById(fresh.getId()).orElseThrow();
        assertThat(reloaded.getCategoryId()).isEqualTo(leaf.getId());
        assertThat(reloaded.getCategoryProposal()).isNull();
        assertThat(reloaded.getMessage()).isEqualTo("Цена с неофициального сайта x");
        assertThat(items.findById(existing.getId()).orElseThrow().getCategoryId()).isNull();
    }

    @Test
    void recategorizeIsRefusedWhileJobIsActive() {
        Long running = jobId();

        assertThatThrownBy(() -> service.recategorize(running)).isInstanceOf(ImportValidationException.class);
    }

    // ---------- Предложения категорий ----------

    @Test
    void rejectProposalClearsItForAllMatchingItems() {
        Long job = jobId();
        CategoryProposal proposal = CategoryProposal.under(106L, "Зубила");
        ImportItem a = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        a.setCategoryProposal(proposal);
        items.save(a);
        ImportItem other = item(job, 2, ImportItemStatus.FOUND, ImportDecision.NEW);
        other.setCategoryProposal(CategoryProposal.under(106L, "Кусачки"));
        items.save(other);

        int count = service.rejectProposal(job, proposal);

        assertThat(count).isEqualTo(1);
        assertThat(items.findById(a.getId()).orElseThrow().getCategoryProposal()).isNull();
        assertThat(items.findById(other.getId()).orElseThrow().getCategoryProposal()).isNotNull();
    }

    @Test
    void renameProposalReplacesNameButKeepsParent() {
        Long job = jobId();
        CategoryProposal proposal = CategoryProposal.under(106L, "Зубила");
        ImportItem a = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        a.setCategoryProposal(proposal);
        items.save(a);

        service.renameProposal(job, proposal, "  Зубила и долота ");

        CategoryProposal renamed = items.findById(a.getId()).orElseThrow().getCategoryProposal();
        assertThat(renamed).isEqualTo(CategoryProposal.under(106L, "Зубила и долота"));
        assertThatThrownBy(() -> service.renameProposal(job, renamed, " "))
                .isInstanceOf(ImportValidationException.class);
    }

    @Test
    void renameAcceptedProposalResetsAcceptance() {
        Long job = readyJobId();
        CategoryProposal proposal = CategoryProposal.under(106L, "Зубила").asAccepted();
        ImportItem item = item(job, 1, ImportItemStatus.FOUND, ImportDecision.NEW);
        item.setCategoryProposal(proposal);
        items.save(item);

        service.renameProposal(job, proposal, "Зубила и долота");

        CategoryProposal renamed = items.findById(item.getId()).orElseThrow().getCategoryProposal();
        assertThat(renamed).isEqualTo(CategoryProposal.under(106L, "Зубила и долота"));
        assertThat(renamed.accepted()).isFalse();
    }
}
