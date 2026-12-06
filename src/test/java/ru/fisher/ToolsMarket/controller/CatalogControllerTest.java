package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.service.CategoryService;
import ru.fisher.ToolsMarket.service.ProductService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class CatalogControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private ProductService productService;

    @Test
    void truncatedUrlRedirectsToCanonical() throws Exception {
        productRepository.save(product("test_tovar-СКЛАД1"));

        mockMvc.perform(get("/product/test_tovar-"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location",
                        "/product/test_tovar-%D0%A1%D0%9A%D0%9B%D0%90%D0%941"));
    }

    @Test
    void legacySkuUrlRedirectsToCanonical() throws Exception {
        productRepository.save(product("test_legacy_tovar"));

        mockMvc.perform(get("/product/test_legacy_tovar-OLD-SKU"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/product/test_legacy_tovar"));
    }

    @Test
    void legacyUnknownProductUrlReturns410() throws Exception {
        mockMvc.perform(get("/product/no-such-product-123"))
                .andExpect(status().isGone());
    }

    @Test
    void plainUnknownProductUrlReturns404() throws Exception {
        mockMvc.perform(get("/product/no-such-product"))
                .andExpect(status().isNotFound());
    }

    @Test
    void ambiguousPrefixReturns404() throws Exception {
        productRepository.save(product("test_tovar-СКЛАД1"));
        productRepository.save(product("test_tovar-СКЛАД2"));

        mockMvc.perform(get("/product/test_tovar-"))
                .andExpect(status().isNotFound());
    }

    @Test
    void noMatchReturns404() throws Exception {
        mockMvc.perform(get("/product/no-such-product-"))
                .andExpect(status().isNotFound());
    }

    @Test
    void hugeCategoryPageRedirectsToLastPageInsteadOf500() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Category category = categoryService.saveEntity(Category.builder()
                .title("cat-" + suffix)
                .name("Категория " + suffix)
                .description("Описание")
                .sortOrder(0)
                .createdAt(Instant.now())
                .build());

        Product product = product("test_tovar-" + suffix);
        product.setCategories(new HashSet<>(Set.of(category)));
        productService.saveEntity(product);

        mockMvc.perform(get("/category/" + category.getTitle()).param("page", "344043320"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location",
                        "/category/" + category.getTitle() + "?page=0&sort=name_asc"));
    }

    private Product product(String title) {
        Product p = new Product();
        p.setTitle(title);
        p.setSku("SKU-" + title.hashCode());
        p.setName("Test");
        p.setPrice(BigDecimal.ONE);
        p.setActive(true);
        return p;
    }
}
