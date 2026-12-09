package ru.fisher.ToolsMarket.supplierimport;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Attribute;
import ru.fisher.ToolsMarket.models.AttributeType;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAttributeValue;
import ru.fisher.ToolsMarket.repository.AttributeRepository;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.model.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class ItemApplierTest {

    @Autowired
    private ItemApplier applier;
    @Autowired
    private ProductRepository products;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private AttributeRepository attributes;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager em;

    private Category root() {
        Category c = new Category();
        c.setName("Импорттест корень");
        c.setTitle("importtest_root");
        return categories.save(c);
    }

    private Category leaf(Category parent) {
        Category c = new Category();
        c.setName("Импорттест лист");
        c.setTitle("importtest_list");
        c.setParent(parent);
        return categories.save(c);
    }

    private Product existingProduct(String price) {
        Product p = new Product();
        p.setSku("IMPORTTEST-E1");
        p.setName("Существующий товар");
        p.setTitle("importtest-e1");
        p.setPrice(new BigDecimal(price));
        p.getCategories().add(leaf(root()));
        return products.saveAndFlush(p);
    }

    private ImportItem foundItem(ImportDecision decision) {
        ImportItem item = new ImportItem();
        item.setJobId(1L);
        item.setRowNum(1);
        item.setRawText("raw");
        item.setStatus(ImportItemStatus.FOUND);
        item.setDecision(decision);
        item.setSku("IMPORTTEST-N1");
        item.setName("Новый товар импорта");
        item.setFinalPrice(new BigDecimal("640.00"));
        item.setProposedPrice(new BigDecimal("640.00"));
        item.setSourceUrl("https://sturmtools.ru/catalog/x/");
        item.setSourceSite("sturmtools.ru");
        item.setDescription("<p>Описание товара</p>");
        return item;
    }

    private List<String> categoryTitlesOf(Long productId) {
        em.flush();
        return jdbc.queryForList(
                "SELECT c.title FROM product_category pc JOIN category c ON c.id = pc.category_id WHERE pc.product_id = ?",
                String.class, productId);
    }

    // ---------- Применимость ----------

    @Test
    void applicabilityRules() {
        assertThat(ItemApplier.isApplicable(foundItem(ImportDecision.AUTO_UPDATE))).isTrue();
        assertThat(ItemApplier.isApplicable(foundItem(ImportDecision.NEW))).isTrue();
        assertThat(ItemApplier.isApplicable(foundItem(ImportDecision.NEEDS_APPROVAL))).isFalse();
        assertThat(ItemApplier.isApplicable(foundItem(ImportDecision.MANUAL_PRICE))).isFalse();

        ImportItem approved = foundItem(ImportDecision.NEEDS_APPROVAL);
        approved.setApproved(true);
        assertThat(ItemApplier.isApplicable(approved)).isTrue();

        approved.setRejected(true);
        assertThat(ItemApplier.isApplicable(approved)).isFalse();

        ImportItem done = foundItem(ImportDecision.NEW);
        done.setAppliedAt(java.time.Instant.now());
        assertThat(ItemApplier.isApplicable(done)).isFalse();

        ImportItem unchangedWithoutProduct = foundItem(ImportDecision.UNCHANGED);
        assertThat(ItemApplier.isApplicable(unchangedWithoutProduct)).isFalse();
        unchangedWithoutProduct.setProductId(1L);
        assertThat(ItemApplier.isApplicable(unchangedWithoutProduct)).isTrue();

        ImportItem failed = foundItem(ImportDecision.NEW);
        failed.setStatus(ImportItemStatus.ERROR);
        assertThat(ItemApplier.isApplicable(failed)).isFalse();
    }

    // ---------- Существующий товар ----------

    @Test
    void autoUpdateChangesPriceAndSavesSourceButKeepsCategory() {
        Product product = existingProduct("620.00");
        ImportItem item = foundItem(ImportDecision.AUTO_UPDATE);
        item.setProductId(product.getId());

        applier.apply(item, 42L, new ItemApplier.Context());

        assertThat(item.getAppliedAt()).isNotNull();
        Product reloaded = products.findById(product.getId()).orElseThrow();
        assertThat(reloaded.getPrice()).isEqualByComparingTo("640");
        assertThat(reloaded.getSourceUrl()).isEqualTo("https://sturmtools.ru/catalog/x/");
        assertThat(reloaded.getSourceSite()).isEqualTo("sturmtools.ru");
        assertThat(reloaded.getSourceCheckedAt()).isNotNull();
        assertThat(reloaded.getUpdatedByUserId()).isEqualTo(42L);
        assertThat(categoryTitlesOf(product.getId())).containsExactly("importtest_list");
        assertThat(reloaded.getName()).isEqualTo("Существующий товар");
    }

    @Test
    void unchangedDecisionDoesNotTouchPriceButRemembersSource() {
        Product product = existingProduct("620.00");
        ImportItem item = foundItem(ImportDecision.UNCHANGED);
        item.setProductId(product.getId());

        applier.apply(item, 1L, new ItemApplier.Context());

        Product reloaded = products.findById(product.getId()).orElseThrow();
        assertThat(reloaded.getPrice()).isEqualByComparingTo("620");
        assertThat(reloaded.getSourceUrl()).isNotNull();
    }

    @Test
    void approvedPriceFromAdminIsApplied() {
        Product product = existingProduct("620.00");
        ImportItem item = foundItem(ImportDecision.MANUAL_PRICE);
        item.setProductId(product.getId());
        item.setProposedPrice(null);
        item.setFinalPrice(new BigDecimal("555.50"));
        item.setApproved(true);

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(products.findById(product.getId()).orElseThrow().getPrice()).isEqualByComparingTo("555.50");
    }

    @Test
    void missingPriceFailsTheItemOnly() {
        Product product = existingProduct("620.00");
        ImportItem item = foundItem(ImportDecision.MANUAL_PRICE);
        item.setProductId(product.getId());
        item.setProposedPrice(null);
        item.setFinalPrice(null);
        item.setApproved(true);

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.ERROR);
        assertThat(item.getMessage()).contains("Не указана цена");
        assertThat(item.getAppliedAt()).isNull();
        assertThat(products.findById(product.getId()).orElseThrow().getPrice()).isEqualByComparingTo("620");
    }

    @Test
    void deletedProductFailsTheItem() {
        ImportItem item = foundItem(ImportDecision.AUTO_UPDATE);
        item.setProductId(-5L);

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.ERROR);
        assertThat(item.getMessage()).contains("Товар удалён");
    }

    @Test
    void existingProductReplacesSpecsAndCreatesNewAttributes() {
        Product product = existingProduct("620.00");
        Category category = product.getCategories().iterator().next();
        attributes.save(Attribute.builder()
                .name("Вес рабочей части").unit("гр").type(AttributeType.STRING).category(category).sortOrder(1).build());
        Attribute material = attributes.save(Attribute.builder()
                .name("Материал").type(AttributeType.STRING).category(category).sortOrder(2).build());
        product.getAttributeValues().add(ProductAttributeValue.builder()
                .product(product).attribute(material).value("сталь").sortOrder(2).build());
        em.flush();

        ImportItem item = foundItem(ImportDecision.AUTO_UPDATE);
        item.setProductId(product.getId());
        item.setSpecs(List.of(
                new SpecValue("Вес рабочей части", "гр", "600"),
                new SpecValue("Материал", null, "дерево"),
                new SpecValue("Цвет", null, "красный")));

        applier.apply(item, 1L, new ItemApplier.Context());
        em.flush();

        Map<String, Object> valueByAttribute = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT a.name AS name, pav.value AS value FROM product_attribute_values pav "
                        + "JOIN attribute a ON a.id = pav.attribute_id WHERE pav.product_id = ?", product.getId())) {
            valueByAttribute.put((String) row.get("name"), row.get("value"));
        }
        assertThat(valueByAttribute)
                .containsEntry("Вес рабочей части", "600")
                .containsEntry("Материал", "дерево")
                .containsEntry("Цвет", "красный");
        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId())).hasSize(3);
    }

    @Test
    void existingProductGetsSiteNameAndDescriptionButKeepsTitleAndCategory() {
        Product product = existingProduct("620.00");
        ImportItem item = foundItem(ImportDecision.AUTO_UPDATE);
        item.setProductId(product.getId());
        item.setSourceName("Название с сайта поставщика");
        item.setDescription("<p>Новое описание</p>");

        applier.apply(item, 1L, new ItemApplier.Context());

        Product reloaded = products.findById(product.getId()).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("Название с сайта поставщика");
        assertThat(reloaded.getDescription()).isEqualTo("<p>Новое описание</p>");
        assertThat(reloaded.getTitle()).isEqualTo("importtest-e1");
        assertThat(categoryTitlesOf(product.getId())).containsExactly("importtest_list");
    }

    @Test
    void emptySiteNameAndDescriptionDoNotOverwriteExisting() {
        Product product = existingProduct("620.00");
        ImportItem item = foundItem(ImportDecision.AUTO_UPDATE);
        item.setProductId(product.getId());
        item.setSourceName(" ");
        item.setDescription(null);

        applier.apply(item, 1L, new ItemApplier.Context());

        Product reloaded = products.findById(product.getId()).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("Существующий товар");
        assertThat(reloaded.getDescription()).isNull();
    }

    // ---------- Новый товар ----------

    @Test
    void newProductWithoutCategoryGoesToOtherAndGetsSpecs() {
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setSpecs(List.of(new SpecValue("Вес рабочей части", "гр", "600")));

        applier.apply(item, 7L, new ItemApplier.Context());

        assertThat(item.getAppliedAt()).isNotNull();
        assertThat(item.getProductId()).isNotNull();
        Product product = products.findById(item.getProductId()).orElseThrow();
        assertThat(product.getSku()).isEqualTo("IMPORTTEST-N1");
        assertThat(product.getPrice()).isEqualByComparingTo("640");
        assertThat(product.isActive()).isTrue();
        assertThat(product.getCreatedByUserId()).isEqualTo(7L);
        assertThat(product.getShortDescription()).isEqualTo("Описание товара");
        assertThat(product.getSourceUrl()).isEqualTo("https://sturmtools.ru/catalog/x/");
        assertThat(categoryTitlesOf(product.getId())).containsExactly("prochie");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_attribute_values pav JOIN attribute a ON a.id = pav.attribute_id "
                        + "JOIN category c ON c.id = a.category_id WHERE pav.product_id = ? AND c.title = 'prochie' AND a.unit = 'гр'",
                Integer.class, product.getId())).isEqualTo(1);
    }

    @Test
    void newProductIsPlacedInExistingLeaf() {
        Category leaf = leaf(root());
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setCategoryId(leaf.getId());

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(categoryTitlesOf(item.getProductId())).containsExactly("importtest_list");
    }

    @Test
    void rootCategoryIsNotAcceptedForProducts() {
        Category root = root();
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setCategoryId(root.getId());

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(categoryTitlesOf(item.getProductId())).containsExactly("prochie");
    }

    @Test
    void categoryWithChildrenIsNotAcceptedForProducts() {
        Category parentOfLeaf = leaf(root());
        Category child = new Category();
        child.setName("Импорттест вложенный");
        child.setTitle("importtest_nested");
        child.setParent(parentOfLeaf);
        categories.save(child);
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setCategoryId(parentOfLeaf.getId());

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(categoryTitlesOf(item.getProductId())).containsExactly("prochie");
    }

    @Test
    void proposalCreatesCategoryOnceForSeveralItems() {
        Category root = root();
        CategoryProposal proposal = CategoryProposal.under(root.getId(), "Импорттест новый лист");
        ItemApplier.Context context = new ItemApplier.Context();
        ImportItem first = foundItem(ImportDecision.NEW);
        first.setCategoryProposal(proposal);
        ImportItem second = foundItem(ImportDecision.NEW);
        second.setSku("IMPORTTEST-N2");
        second.setName("Второй новый товар");
        second.setCategoryProposal(proposal);

        applier.apply(first, 1L, context);
        applier.apply(second, 1L, context);

        assertThat(categoryTitlesOf(first.getProductId())).containsExactly("importtest_novyy_list");
        assertThat(categoryTitlesOf(second.getProductId())).containsExactly("importtest_novyy_list");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM category WHERE name = 'Импорттест новый лист'", Integer.class)).isEqualTo(1);
    }

    @Test
    void acceptedProposalStillCreatesCategory() {
        Category root = root();
        CategoryProposal proposal = CategoryProposal.under(root.getId(), "Импорттест согласованный лист").asAccepted();
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setCategoryProposal(proposal);

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(categoryTitlesOf(item.getProductId())).containsExactly("importtest_soglasovannyy_list");
    }

    @Test
    void proposalInsideCategoryWithProductsFallsBackToOther() {
        Product occupant = existingProduct("100.00");
        Category occupied = occupant.getCategories().iterator().next();
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setCategoryProposal(CategoryProposal.under(occupied.getId(), "Импорттест вложенный"));

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(categoryTitlesOf(item.getProductId())).containsExactly("prochie");
    }

    @Test
    void duplicateSkuFailsTheItem() {
        existingProduct("100.00");
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setSku("IMPORTTEST-E1");

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.ERROR);
        assertThat(item.getMessage()).contains("уже есть");
    }

    @Test
    void newProductWithoutPriceFailsTheItem() {
        ImportItem item = foundItem(ImportDecision.NEW);
        item.setFinalPrice(null);
        item.setProposedPrice(null);

        applier.apply(item, 1L, new ItemApplier.Context());

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.ERROR);
        assertThat(products.existsBySku("IMPORTTEST-N1")).isFalse();
    }

    @Test
    void titleWithSlashInSkuIsUrlSafeAndUnique() {
        ImportItem first = foundItem(ImportDecision.NEW);
        first.setSku("IMPORTTEST/N1");
        ImportItem second = foundItem(ImportDecision.NEW);
        second.setSku("IMPORTTEST_N1");

        applier.apply(first, 1L, new ItemApplier.Context());
        applier.apply(second, 1L, new ItemApplier.Context());

        String firstTitle = products.findById(first.getProductId()).orElseThrow().getTitle();
        String secondTitle = products.findById(second.getProductId()).orElseThrow().getTitle();
        assertThat(firstTitle).doesNotContain("/");
        assertThat(secondTitle).isNotEqualTo(firstTitle);
    }
}
