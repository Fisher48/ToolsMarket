package ru.fisher.ToolsMarket.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.*;
import ru.fisher.ToolsMarket.repository.AttributeRepository;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryProvisioner;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class AttributeRemapServiceTest {

    @Autowired
    private AttributeRemapService service;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private AttributeRepository attributes;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager em;

    private Category other;
    private Category target;
    private Product product;

    private Category category(String name, String title) {
        Category c = new Category();
        c.setName(name);
        c.setTitle(title);
        return categories.save(c);
    }

    private Attribute attribute(Category category, String name, String unit, int sortOrder) {
        return attributes.save(Attribute.builder()
                .name(name).unit(unit).type(AttributeType.STRING).category(category).sortOrder(sortOrder).build());
    }

    private void value(Attribute attribute, String value) {
        ProductAttributeValue v = ProductAttributeValue.builder()
                .product(product).attribute(attribute).value(value).sortOrder(attribute.getSortOrder()).build();
        product.getAttributeValues().add(v);
    }

    /** Товар лежит в целевой категории, а часть значений висит на атрибутах «Прочие». */
    private void givenProductInTarget() {
        other = categories.findByTitle(CategoryProvisioner.OTHER_TITLE)
                .orElseGet(() -> category("Прочие", CategoryProvisioner.OTHER_TITLE));
        target = category("Импорттест перенос", "importtest_remap");
        product = new Product();
        product.setSku("IMPORTTEST-R1");
        product.setName("Товар для переноса");
        product.setTitle("importtest-r1");
        product.setPrice(BigDecimal.TEN);
        product.getCategories().add(target);
        em.persist(product);
    }

    private void commitAndDetach() {
        em.flush();
        em.clear();
    }

    private List<String> valuesOf(String attributeName) {
        return valuesOf(attributeName, target.getId());
    }

    private List<String> valuesOf(String attributeName, Long categoryId) {
        em.flush();
        return jdbc.queryForList("""
                SELECT pav.value FROM product_attribute_values pav
                JOIN attribute a ON a.id = pav.attribute_id
                WHERE pav.product_id = ? AND a.name = ? AND a.category_id = ?""",
                String.class, product.getId(), attributeName, categoryId);
    }

    private int attributesNamed(Category category, String name) {
        em.flush();
        return jdbc.queryForObject("SELECT COUNT(*) FROM attribute WHERE category_id = ? AND name = ?",
                Integer.class, category.getId(), name);
    }

    @Test
    void movesValueToMatchingAttributeOfProductCategory() {
        givenProductInTarget();
        Attribute weightOther = attribute(other, "Вес", "кг", 1);
        Attribute weightTarget = attribute(target, "Вес", "кг", 1);
        value(weightOther, "2,5");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.moved()).isEqualTo(1);
        assertThat(result.dropped()).isZero();
        assertThat(valuesOf("Вес")).containsExactly("2,5");
        assertThat(attributes.findByCategoryIdOrderBySortOrder(target.getId()))
                .extracting(Attribute::getId).containsExactly(weightTarget.getId());
    }

    @Test
    void createsAttributeInTargetCategoryWhenNoMatch() {
        givenProductInTarget();
        value(attribute(other, "Длина кабеля", "м", 1), "3");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.moved()).isEqualTo(1);
        assertThat(attributesNamed(target, "Длина кабеля")).isEqualTo(1);
        assertThat(valuesOf("Длина кабеля")).containsExactly("3");
    }

    @Test
    void keepsExistingNonBlankValueAndDropsForeignOne() {
        givenProductInTarget();
        Attribute weightOther = attribute(other, "Масса", null, 1);
        Attribute weightTarget = attribute(target, "Масса", null, 1);
        value(weightOther, "из импорта");
        value(weightTarget, "руками");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.moved()).isZero();
        assertThat(result.dropped()).isEqualTo(1);
        assertThat(valuesOf("Масса")).containsExactly("руками");
    }

    @Test
    void fillsBlankValueOfTargetAttribute() {
        givenProductInTarget();
        Attribute weightOther = attribute(other, "Цвет", null, 1);
        Attribute weightTarget = attribute(target, "Цвет", null, 1);
        value(weightOther, "красный");
        value(weightTarget, "");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.moved()).isEqualTo(1);
        assertThat(valuesOf("Цвет")).containsExactly("красный");
    }

    @Test
    void removesOnlyUnusedAttributesOfOtherCategory() {
        givenProductInTarget();
        Attribute used = attribute(other, "Тест занят", null, 1);
        Attribute free = attribute(other, "Тест свободен", null, 2);
        value(free, "x");
        Product another = new Product();
        another.setSku("IMPORTTEST-R2");
        another.setName("Другой товар");
        another.setTitle("importtest-r2");
        another.setPrice(BigDecimal.TEN);
        em.persist(another);
        another.getAttributeValues().add(ProductAttributeValue.builder()
                .product(another).attribute(used).value("y").sortOrder(1).build());
        value(used, "z");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.removedAttributes()).isEqualTo(1);
        assertThat(attributesNamed(other, "Тест свободен")).isZero();
        assertThat(attributesNamed(other, "Тест занят")).isEqualTo(1);
    }

    @Test
    void doesNotDeleteAttributesOfOrdinaryCategories() {
        givenProductInTarget();
        Category foreign = category("Импорттест чужая", "importtest_foreign");
        value(attribute(foreign, "Чужой атрибут", null, 1), "v");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.moved()).isEqualTo(1);
        assertThat(result.removedAttributes()).isZero();
        assertThat(attributesNamed(foreign, "Чужой атрибут")).isEqualTo(1);
    }

    @Test
    void countsOnlyValuesOfForeignCategories() {
        givenProductInTarget();
        value(attribute(target, "Свой", null, 1), "a");
        value(attribute(other, "Чужой 1", null, 1), "b");
        value(attribute(other, "Чужой 2", null, 2), "c");
        commitAndDetach();

        assertThat(service.countForeignValues(product.getId())).isEqualTo(2);
    }

    @Test
    void nothingToDoWhenAllValuesBelongToProductCategories() {
        givenProductInTarget();
        value(attribute(target, "Свой", null, 1), "a");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.nothingToDo()).isTrue();
        assertThat(service.countForeignValues(product.getId())).isZero();
        assertThat(valuesOf("Свой")).containsExactly("a");
    }

    @Test
    void noCategoriesMeansNoForeignValuesAndNothingToRemap() {
        Product noCategories = new Product();
        noCategories.setSku("IMPORTTEST-NOCAT");
        noCategories.setName("Товар без категорий");
        noCategories.setTitle("importtest-nocat");
        noCategories.setPrice(BigDecimal.TEN);
        em.persist(noCategories);
        commitAndDetach();

        assertThat(service.countForeignValues(noCategories.getId())).isZero();
        assertThat(service.remap(noCategories.getId(), null).nothingToDo()).isTrue();
    }

    @Test
    void createsNameWithUnitWhenSameNameExistsWithDifferentUnit() {
        givenProductInTarget();
        attribute(target, "Мощность", "Вт", 1);
        value(attribute(other, "Мощность", "л.с.", 1), "100");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.moved()).isEqualTo(1);
        assertThat(attributesNamed(target, "Мощность (л.с.)")).isEqualTo(1);
        assertThat(valuesOf("Мощность (л.с.)")).containsExactly("100");
    }

    @Test
    void preservesTypeAndOptionsOfCreatedAttribute() {
        givenProductInTarget();
        Attribute old = attributes.save(Attribute.builder()
                .name("Уровень шума")
                .unit("дБ")
                .type(AttributeType.NUMBER)
                .options("60;70")
                .category(other)
                .sortOrder(1)
                .build());
        value(old, "70");
        commitAndDetach();

        service.remap(product.getId(), null);

        Attribute created = attributes.findByCategoryIdOrderBySortOrder(target.getId()).stream()
                .filter(a -> "Уровень шума".equals(a.getName()))
                .findFirst()
                .orElseThrow();
        assertThat(created.getType()).isEqualTo(AttributeType.NUMBER);
        assertThat(created.getOptions()).isEqualTo("60;70");
        assertThat(created.getUnit()).isEqualTo("дБ");
    }

    @Test
    void whenSeveralForeignValuesMapToOneAttributeChoosesLongestDeterministically() {
        givenProductInTarget();
        Category foreign2 = category("Импорттест чужая2", "importtest_foreign2");
        value(attribute(other, "Масса", null, 1), "1");
        value(attribute(foreign2, "Масса", null, 1), "10 кг");
        commitAndDetach();

        AttributeRemapService.Result result = service.remap(product.getId(), null);

        assertThat(result.moved()).isEqualTo(1);
        assertThat(result.dropped()).isEqualTo(1);
        assertThat(valuesOf("Масса")).containsExactly("10 кг");
    }
}
