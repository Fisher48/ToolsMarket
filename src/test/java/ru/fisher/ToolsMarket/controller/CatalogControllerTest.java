package ru.fisher.ToolsMarket.controller;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.models.ProductType;
import ru.fisher.ToolsMarket.models.UserDiscount;
import ru.fisher.ToolsMarket.models.UserType;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.repository.UserDiscountRepository;
import ru.fisher.ToolsMarket.service.CategoryService;
import ru.fisher.ToolsMarket.service.ProductService;
import ru.fisher.ToolsMarket.service.UserService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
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

    @Autowired
    private UserService userService;

    @Autowired
    private UserDiscountRepository userDiscountRepository;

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
                        "/category/" + category.getTitle() + "?page=0&sort=name_asc&size=20"));
    }

    @Test
    void categoryUsesDefaultPageSizeTwentyAndExposesSelector() throws Exception {
        Category category = createCategory();

        MvcResult result = mockMvc.perform(get("/category/" + category.getTitle()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSize", 20))
                .andExpect(model().attribute("sizes", List.of(20, 40, 60, 100)))
                .andExpect(content().string(containsString("id=\"pageSizeSelect\"")))
                .andReturn();

        Page<?> products = (Page<?>) result.getModelAndView().getModel().get("products");
        assertEquals(20, products.getSize());
    }

    @Test
    void categorySizeParameterUpdatesModelAndCookie() throws Exception {
        Category category = createCategory();

        MvcResult result = mockMvc.perform(get("/category/" + category.getTitle())
                        .param("size", "60").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSize", 60))
                .andExpect(cookie().value("catalog_page_size", "60"))
                .andReturn();

        Page<?> products = (Page<?>) result.getModelAndView().getModel().get("products");
        assertEquals(60, products.getSize());
    }

    @Test
    void categoryCookieRestoresPageSize() throws Exception {
        Category category = createCategory();

        MvcResult result = mockMvc.perform(get("/category/" + category.getTitle())
                        .cookie(new Cookie("catalog_page_size", "40"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSize", 40))
                .andReturn();

        Page<?> products = (Page<?>) result.getModelAndView().getModel().get("products");
        assertEquals(40, products.getSize());
    }

    @Test
    void categoryInvalidSizeFallsBackToCookie() throws Exception {
        Category category = createCategory();

        MvcResult result = mockMvc.perform(get("/category/" + category.getTitle())
                        .param("size", "999")
                        .cookie(new Cookie("catalog_page_size", "40"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSize", 40))
                .andReturn();

        Page<?> products = (Page<?>) result.getModelAndView().getModel().get("products");
        assertEquals(40, products.getSize());
    }

    @Test
    void categoryLargePageRedirectPreservesExplicitSize() throws Exception {
        Category category = createCategory();
        Product product = product("test_cat_size_" + UUID.randomUUID().toString().substring(0, 8));
        product.setCategories(new HashSet<>(Set.of(category)));
        productService.saveEntity(product);

        mockMvc.perform(get("/category/" + category.getTitle())
                        .param("page", "344043320")
                        .param("size", "60"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location",
                        "/category/" + category.getTitle() + "?page=0&sort=name_asc&size=60"));
    }

    @Test
    void searchUsesDefaultPageSizeAndSizeParameter() throws Exception {
        MvcResult defaultResult = mockMvc.perform(get("/search")
                        .param("q", "несуществующийзапрос12345")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSize", 20))
                .andExpect(model().attribute("sizes", List.of(20, 40, 60, 100)))
                .andReturn();

        Page<?> defaultResults = (Page<?>) defaultResult.getModelAndView().getModel().get("results");
        assertEquals(20, defaultResults.getSize());

        MvcResult sizedResult = mockMvc.perform(get("/search")
                        .param("q", "несуществующийзапрос12345")
                        .param("size", "40")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSize", 40))
                .andExpect(cookie().value("catalog_page_size", "40"))
                .andReturn();

        Page<?> sizedResults = (Page<?>) sizedResult.getModelAndView().getModel().get("results");
        assertEquals(40, sizedResults.getSize());
    }

    @Test
    void searchCookieRestoresPageSize() throws Exception {
        MvcResult result = mockMvc.perform(get("/search")
                        .param("q", "несуществующийзапрос12345")
                        .cookie(new Cookie("catalog_page_size", "100"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSize", 100))
                .andReturn();

        Page<?> results = (Page<?>) result.getModelAndView().getModel().get("results");
        assertEquals(100, results.getSize());
    }

    private Category createCategory() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return categoryService.saveEntity(Category.builder()
                .title("cat-" + suffix)
                .name("Категория " + suffix)
                .description("Описание")
                .sortOrder(0)
                .createdAt(Instant.now())
                .build());
    }

    @Test
    void humanViewIncrementsProductViews() throws Exception {
        Product saved = productRepository.save(product("views_human"));

        mockMvc.perform(get("/product/" + saved.getTitle())
                        .with(csrf())
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                                + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"))
                .andExpect(status().isOk());

        assertEquals(1L, productRepository.findByTitle(saved.getTitle()).orElseThrow().getViews());
    }

    @Test
    void botViewDoesNotIncrementProductViews() throws Exception {
        Product saved = productRepository.save(product("views_bot"));

        mockMvc.perform(get("/product/" + saved.getTitle())
                        .with(csrf())
                        .header("User-Agent",
                                "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"))
                .andExpect(status().isOk());

        assertEquals(0L, productRepository.findByTitle(saved.getTitle()).orElseThrow().getViews());
    }

    @Test
    void inactiveProductReturns404() throws Exception {
        Product product = product("test_inactive_hidden");
        product.setActive(false);
        Product saved = productRepository.save(product);

        mockMvc.perform(get("/product/" + saved.getTitle()))
                .andExpect(status().isNotFound());

        assertEquals(0L, productRepository.findByTitle(saved.getTitle()).orElseThrow().getViews());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanPreviewInactiveProduct() throws Exception {
        Product product = product("test_inactive_admin_preview");
        product.setActive(false);
        Product saved = productRepository.save(product);

        mockMvc.perform(get("/product/" + saved.getTitle())
                        .param("admin", "true")
                        .with(csrf()))
                .andExpect(status().isOk());

        assertEquals(0L, productRepository.findByTitle(saved.getTitle()).orElseThrow().getViews());
    }

    @Test
    void nonAdminCannotPreviewInactiveProduct() throws Exception {
        Product product = product("test_inactive_no_preview");
        product.setActive(false);
        Product saved = productRepository.save(product);

        mockMvc.perform(get("/product/" + saved.getTitle())
                        .param("admin", "true")
                        .with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void productPageShowsAvailabilitySelectorWithCurrentStatus() throws Exception {
        Product product = product("test_availability_selector");
        product.setAvailability(ProductAvailability.ON_ORDER);
        Product saved = productRepository.save(product);

        mockMvc.perform(get("/product/" + saved.getTitle()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("availabilities", ProductAvailability.values()))
                .andExpect(content().string(containsString("id=\"availabilityQuick\"")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<option value=\"ON_ORDER\"\\s+selected=\"selected\">Под заказ</option>.*")))
                .andExpect(content().string(containsString("Нет в наличии")));
    }

    @Test
    @WithMockUser(username = "discount_user")
    void categoryShowsDiscountForOutOfStockProduct() throws Exception {
        createDiscountUser();
        Category category = createCategory();
        Product product = product("test_discount_out_of_stock_category");
        product.setProductType(ProductType.TOOL);
        product.setAvailability(ProductAvailability.OUT_OF_STOCK);
        product.setPrice(new BigDecimal("100.00"));
        product.setCategories(new HashSet<>(Set.of(category)));
        productRepository.saveAndFlush(product);

        mockMvc.perform(get("/category/" + category.getTitle()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("price-discounted")))
                .andExpect(content().string(containsString("80 ₽")))
                .andExpect(content().string(containsString("Нет в наличии")))
                .andExpect(content().string(not(containsString("Последняя цена"))));
    }

    @Test
    @WithMockUser(username = "discount_user")
    void productPageShowsDiscountForOnOrderProduct() throws Exception {
        createDiscountUser();
        Product product = product("test_discount_on_order_product");
        product.setProductType(ProductType.TOOL);
        product.setAvailability(ProductAvailability.ON_ORDER);
        product.setPrice(new BigDecimal("100.00"));
        Product saved = productRepository.saveAndFlush(product);

        mockMvc.perform(get("/product/" + saved.getTitle()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("price-discounted-lg")))
                .andExpect(content().string(containsString("80 ₽")))
                .andExpect(content().string(containsString("Под заказ")))
                .andExpect(content().string(not(containsString("Последняя цена"))));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void productPageShowsProminentLastPriceAndAlignedSku() throws Exception {
        Product product = product("test_out_of_stock_price");
        product.setAvailability(ProductAvailability.OUT_OF_STOCK);
        product.setSku("SKU-LAST-123");
        Product saved = productRepository.save(product);

        mockMvc.perform(get("/product/" + saved.getTitle()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern(
                        "(?s).*<span class=\"display-6 fw-bold text-muted price-main\">.*")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<div class=\"text-muted small mt-2\">Артикул: SKU-LAST-123</div>.*")))
                .andExpect(content().string(containsString("Нет в наличии")));
    }

    private void createDiscountUser() {
        userService.createAdminUser("discount_user", "discount_user@example.com", "password");
        userDiscountRepository.saveAndFlush(UserDiscount.builder()
                .userType(UserType.REGULAR)
                .productType(ProductType.TOOL)
                .discountPercentage(new BigDecimal("20"))
                .active(true)
                .createdAt(Instant.now())
                .build());
    }

    private Product product(String title) {
        Product p = new Product();
        p.setTitle(title);
        p.setSku("SKU-" + title.hashCode());
        p.setName("Test");
        p.setPrice(BigDecimal.ONE);
        p.setCurrency("RUB");
        p.setActive(true);
        return p;
    }
}
