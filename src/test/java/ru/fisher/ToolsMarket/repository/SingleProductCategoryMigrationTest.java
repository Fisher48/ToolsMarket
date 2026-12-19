package ru.fisher.ToolsMarket.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class SingleProductCategoryMigrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ProductRepository products;
    @Autowired
    private CategoryRepository categories;

    @Test
    void uniqueProductCategoryIndexExists() {
        String indexDef = jdbc.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = 'public' AND indexname = 'uk_product_category_product'
                """, String.class);

        assertThat(indexDef)
                .containsIgnoringCase("UNIQUE")
                .contains("(product_id)");
    }

    @Test
    void secondCategoryForSameProductIsRejectedByDatabase() {
        String suffix = UUID.randomUUID().toString();
        Instant now = Instant.now();
        Category first = categories.saveAndFlush(Category.builder()
                .name("V28 первая " + suffix)
                .title("v28-first-" + suffix)
                .sortOrder(0)
                .createdAt(now)
                .build());
        Category second = categories.saveAndFlush(Category.builder()
                .name("V28 вторая " + suffix)
                .title("v28-second-" + suffix)
                .sortOrder(0)
                .createdAt(now)
                .build());
        Product product = products.saveAndFlush(Product.builder()
                .name("V28 товар")
                .title("v28-product-" + suffix)
                .sku("V28-" + suffix)
                .price(BigDecimal.TEN)
                .currency("RUB")
                .active(true)
                .productType(ProductType.OTHER)
                .views(0L)
                .createdAt(now)
                .updatedAt(now)
                .build());

        jdbc.update("INSERT INTO product_category (product_id, category_id) VALUES (?, ?)",
                product.getId(), first.getId());

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO product_category (product_id, category_id) VALUES (?, ?)",
                product.getId(), second.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
