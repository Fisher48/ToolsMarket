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
import ru.fisher.ToolsMarket.repository.ProductRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class AttributeServicePersistenceTest {

    @Autowired
    private AttributeService attributeService;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private AttributeRepository attributeRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager em;

    private Category category(String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Category category = new Category();
        category.setName(prefix + " " + suffix);
        category.setTitle(prefix.toLowerCase().replace(' ', '_') + "_" + suffix);
        return categoryRepository.save(category);
    }

    private Attribute attribute(Category category, String name, String unit, int sortOrder) {
        return attributeRepository.save(Attribute.builder()
                .name(name)
                .unit(unit)
                .type(AttributeType.STRING)
                .category(category)
                .sortOrder(sortOrder)
                .build());
    }

    private Product givenProductWithOwnAndForeignValues(Category own, Category foreign,
                                                        Attribute ownAttribute, Attribute foreignAttribute) {
        Product product = new Product();
        product.setSku("ATTRSVC-" + UUID.randomUUID().toString().substring(0, 8));
        product.setName("Товар для проверки сохранения характеристик");
        product.setTitle("attrsvc-" + UUID.randomUUID().toString().substring(0, 8));
        product.setPrice(BigDecimal.TEN);
        product.getCategories().add(own);
        product.getAttributeValues().add(ProductAttributeValue.builder()
                .product(product)
                .attribute(ownAttribute)
                .value("старое")
                .sortOrder(1)
                .build());
        product.getAttributeValues().add(ProductAttributeValue.builder()
                .product(product)
                .attribute(foreignAttribute)
                .value("чужое")
                .sortOrder(1)
                .build());
        return productRepository.saveAndFlush(product);
    }

    private void assertRowsUpdatedAndForeignKept(Long productId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT a.name AS attribute_name, pav.value AS value
                FROM product_attribute_values pav
                JOIN attribute a ON a.id = pav.attribute_id
                WHERE pav.product_id = ?
                ORDER BY a.id""", productId);
        assertThat(rows).hasSize(2);
        assertThat(rows)
                .extracting(row -> row.get("attribute_name"))
                .containsExactlyInAnyOrder("Мощность", "Чужой атрибут");
        assertThat(rows)
                .filteredOn(row -> "Мощность".equals(row.get("attribute_name")))
                .extracting(row -> row.get("value"))
                .containsExactly("новое");
        assertThat(rows)
                .filteredOn(row -> "Чужой атрибут".equals(row.get("attribute_name")))
                .extracting(row -> row.get("value"))
                .containsExactly("чужое");
    }

    @Test
    void managedProductSaveUpdatesOwnValuesAndKeepsForeignValues() {
        Category own = category("Своя");
        Category foreign = category("Чужая");
        Attribute ownAttribute = attribute(own, "Мощность", "Вт", 1);
        Attribute foreignAttribute = attribute(foreign, "Чужой атрибут", null, 1);
        Product product = givenProductWithOwnAndForeignValues(own, foreign, ownAttribute, foreignAttribute);
        Long productId = product.getId();

        Product loaded = productRepository.findWithDetailsById(productId).orElseThrow();
        attributeService.saveProductAttributes(loaded, Map.of(
                ownAttribute.getId(), "новое",
                foreignAttribute.getId(), "не должно попасть в чужой атрибут"
        ));
        productRepository.flush();

        assertRowsUpdatedAndForeignKept(productId);
    }

    @Test
    void detachedProductSaveUpdatesOwnValuesAndKeepsForeignValues() {
        Category own = category("Своя Detached");
        Category foreign = category("Чужая Detached");
        Attribute ownAttribute = attribute(own, "Мощность", "Вт", 1);
        Attribute foreignAttribute = attribute(foreign, "Чужой атрибут", null, 1);
        Product product = givenProductWithOwnAndForeignValues(own, foreign, ownAttribute, foreignAttribute);
        Long productId = product.getId();

        Product loaded = productRepository.findWithDetailsById(productId).orElseThrow();
        em.clear();
        attributeService.saveProductAttributes(loaded, Map.of(
                ownAttribute.getId(), "новое",
                foreignAttribute.getId(), "не должно попасть в чужой атрибут"
        ));
        em.flush();

        assertRowsUpdatedAndForeignKept(productId);
    }
}
