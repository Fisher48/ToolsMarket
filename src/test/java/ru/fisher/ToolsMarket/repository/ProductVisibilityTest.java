package ru.fisher.ToolsMarket.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Product;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class ProductVisibilityTest {

    @Autowired
    private ProductRepository productRepository;

    @Test
    void sitemapExcludesInactiveProducts() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Product active = productRepository.saveAndFlush(product("visible-" + suffix, true));
        Product inactive = productRepository.saveAndFlush(product("hidden-" + suffix, false));

        List<String> titles = productRepository.findAllForSitemap().stream()
                .map(row -> (String) row[0])
                .toList();

        assertThat(titles).contains(active.getTitle());
        assertThat(titles).doesNotContain(inactive.getTitle());
    }

    @Test
    void canonicalLookupsIgnoreInactiveProducts() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Product active = productRepository.saveAndFlush(product("prefix-" + suffix, true));
        Product inactive = productRepository.saveAndFlush(product("prefix-" + suffix + "-hidden", false));

        assertThat(productRepository.findTitlesByPrefix("prefix-" + suffix))
                .contains(active.getTitle())
                .doesNotContain(inactive.getTitle());
        assertThat(productRepository.findTitlesByTitleIn(
                List.of(active.getTitle(), inactive.getTitle())))
                .containsExactly(active.getTitle());
    }

    private Product product(String title, boolean active) {
        Product product = new Product();
        product.setTitle(title);
        product.setName("Товар " + title);
        product.setSku("SKU-" + title);
        product.setActive(active);
        return product;
    }
}
