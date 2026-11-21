package ru.fisher.ToolsMarket.supplierimport.category;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.supplierimport.model.CategoryProposal;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Работает на реальной БД; каждый тест откатывается. Имена с префиксом «Импорттест», чтобы не пересекаться с данными. */
@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class CategoryProvisionerTest {

    @Autowired
    private CategoryProvisioner provisioner;
    @Autowired
    private CategoryTreeLoader loader;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager em;

    private Category root(String name, String title) {
        Category c = new Category();
        c.setName(name);
        c.setTitle(title);
        return categories.save(c);
    }

    private Category leaf(String name, String title, Category parent) {
        Category c = new Category();
        c.setName(name);
        c.setTitle(title);
        c.setParent(parent);
        return categories.save(c);
    }

    private void putProductInto(Category category, String sku) {
        Product p = new Product();
        p.setSku(sku);
        p.setName("Товар " + sku);
        p.setTitle("product-" + sku);
        p.setPrice(BigDecimal.TEN);
        p.getCategories().add(category);
        em.persist(p);
        em.flush();
    }

    // ---------- «Прочие» ----------

    @Test
    void ensureOtherCreatesRootLeafOnceAndReusesIt() {
        Category first = provisioner.ensureOther();
        Category second = provisioner.ensureOther();

        assertThat(first.getId()).isEqualTo(second.getId());
        assertThat(first.getName()).isEqualTo("Прочие");
        assertThat(first.getTitle()).isEqualTo("prochie");
        assertThat(first.getParent()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM category WHERE title = 'prochie'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void ensureOtherGoesAfterExistingRoots() {
        Category other = provisioner.ensureOther();

        Integer maxOfOthers = jdbc.queryForObject(
                "SELECT MAX(sort_order) FROM category WHERE parent_id IS NULL AND id <> ?", Integer.class, other.getId());
        assertThat(other.getSortOrder()).isGreaterThanOrEqualTo(maxOfOthers == null ? 0 : maxOfOthers);
    }

    // ---------- Предложения ----------

    @Test
    void createsLeafUnderEmptyParent() {
        Category parent = root("Импорттест корень", "importtest_root");

        Optional<Category> created = provisioner.createFromProposal(CategoryProposal.under(parent.getId(), "Импорттест лист"));

        assertThat(created).isPresent();
        assertThat(created.get().getParent().getId()).isEqualTo(parent.getId());
        assertThat(created.get().getTitle()).isEqualTo("importtest_list");
    }

    @Test
    void sameProposalTwiceReusesTheCategory() {
        Category parent = root("Импорттест корень", "importtest_root");

        Category first = provisioner.createFromProposal(CategoryProposal.under(parent.getId(), "Импорттест лист")).orElseThrow();
        Category second = provisioner.createFromProposal(CategoryProposal.under(parent.getId(), "ИМПОРТТЕСТ ЛИСТЫ")).orElseThrow();

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(categories.findByParentId(parent.getId())).hasSize(1);
    }

    @Test
    void refusesToCreateSubcategoryInsideCategoryWithProducts() {
        Category parent = root("Импорттест корень", "importtest_root");
        Category occupied = leaf("Импорттест занятый", "importtest_occupied", parent);
        putProductInto(occupied, "IMPORTTEST-1");

        assertThat(provisioner.createFromProposal(CategoryProposal.under(occupied.getId(), "Импорттест вложенный")))
                .isEmpty();
    }

    @Test
    void refusesWhenParentIsMissingOrNameIsBlank() {
        assertThat(provisioner.createFromProposal(CategoryProposal.under(-1L, "Импорттест"))).isEmpty();
        assertThat(provisioner.createFromProposal(CategoryProposal.under(null, "Импорттест"))).isEmpty();
        assertThat(provisioner.createFromProposal(CategoryProposal.under(1L, " "))).isEmpty();
        assertThat(provisioner.createFromProposal(null)).isEmpty();
    }

    @Test
    void refusesToReuseNamesakeThatHasChildren() {
        Category parent = root("Импорттест корень", "importtest_root");
        Category namesake = leaf("Импорттест лист", "importtest_list", parent);
        leaf("Импорттест под-лист", "importtest_sub", namesake);

        assertThat(provisioner.createFromProposal(CategoryProposal.under(parent.getId(), "Импорттест лист"))).isEmpty();
    }

    @Test
    void newBranchCreatesRootAndLeafAndReusesThemNextTime() {
        Optional<Category> first = provisioner.createFromProposal(CategoryProposal.newBranch("Импорттест ветка", "Импорттест лист"));
        Optional<Category> second = provisioner.createFromProposal(CategoryProposal.newBranch("импорттест ветки", "Импорттест лист"));

        assertThat(first).isPresent();
        assertThat(first.get().getParent()).isNotNull();
        assertThat(first.get().getParent().getParent()).isNull();
        assertThat(second.orElseThrow().getId()).isEqualTo(first.get().getId());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM category WHERE name = 'Импорттест ветка'", Integer.class)).isEqualTo(1);
    }

    @Test
    void newBranchReusesExistingRootAndKeepsItUntouched() {
        Category rootCategory = root("Импорттест корень", "importtest_root");

        Category leafCategory = provisioner.createFromProposal(CategoryProposal.newBranch("Импорттест корень", "Импорттест лист"))
                .orElseThrow();

        assertThat(leafCategory.getParent().getId()).isEqualTo(rootCategory.getId());
        assertThat(rootCategory.getName()).isEqualTo("Импорттест корень");
    }

    @Test
    void titleCollisionGetsDistinctTitle() {
        Category parent = root("Импорттест корень", "importtest_root");
        leaf("Занято другим названием", "importtest_list", parent);

        Category created = provisioner.createFromProposal(CategoryProposal.under(parent.getId(), "Импорттест лист")).orElseThrow();

        assertThat(created.getTitle()).isNotEqualTo("importtest_list").startsWith("importtest_root_importtest_list");
    }

    // ---------- Загрузка дерева ----------

    @Test
    void loaderReportsParentsAndProductCounts() {
        Category parent = root("Импорттест корень", "importtest_root");
        Category child = leaf("Импорттест лист", "importtest_list", parent);
        putProductInto(child, "IMPORTTEST-2");

        CategoryTree tree = loader.load();

        CategoryNode parentNode = tree.find(parent.getId()).orElseThrow();
        CategoryNode childNode = tree.find(child.getId()).orElseThrow();
        assertThat(tree.isRoot(parentNode)).isTrue();
        assertThat(tree.isLeaf(parentNode)).isFalse();
        assertThat(tree.isLeaf(childNode)).isTrue();
        assertThat(childNode.parentId()).isEqualTo(parent.getId());
        assertThat(childNode.productCount()).isEqualTo(1);
        assertThat(parentNode.productCount()).isZero();
        assertThat(tree.rootOf(childNode).id()).isEqualTo(parent.getId());
    }
}
