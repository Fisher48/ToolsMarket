package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductListDto;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.models.ProductType;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.models.UserDiscount;
import ru.fisher.ToolsMarket.models.UserType;
import ru.fisher.ToolsMarket.repository.UserDiscountRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Публичный поиск по каталогу: полнотекстовый вектор вместо
 * LOWER(...) LIKE '%q%' с OR по четырём колонкам.
 */
@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
class ProductSearchFtsTest {

    @Autowired
    private ProductService productService;
    @Autowired
    private UserService userService;
    @Autowired
    private UserDiscountRepository userDiscountRepository;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setup() {
        save("Дрель-шуруповёрт аккумуляторный", "DREIL-SH-18",
                "Два аккумулятора в комплекте, подсветка рабочей зоны");
        save("ПерфораторSDS-plus 800 Вт", "PERF-800",
                "Режим сверления с ударом, кейс");
        save("Тепловая пушка 3 кВт 220В", "TEPL-3KW",
                "Обогреватель для помещений до 30 квадратных метров");
    }

    private void save(String name, String sku, String description) {
        save(name, sku, description, true);
    }

    private void save(String name, String sku, String description, boolean active) {
        save(name, sku, description, active, ProductAvailability.IN_STOCK);
    }

    private void save(String name, String sku, String description, boolean active,
                      ProductAvailability availability) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        productService.saveEntity(Product.builder()
                .name(name)
                .title("fts-" + suffix)
                .sku(sku + "-" + suffix.substring(0, 4))
                .price(new BigDecimal("1500.00"))
                .currency("RUB")
                .shortDescription(description)
                .description(description)
                .productType(ProductType.TOOL)
                .active(active)
                .availability(availability)
                .views(0L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .images(new LinkedHashSet<>())
                .categories(new LinkedHashSet<>())
                .attributeValues(new LinkedHashSet<>())
                .build());
    }

    @AfterEach
    void cleanup() {
        jdbc.update("TRUNCATE product_image, product_category, product_attribute_values, product,"
                + " category, user_discounts, users RESTART IDENTITY CASCADE");
    }

    private List<ProductListDto> search(String query) {
        return productService.searchWithDiscounts(query, null, PageRequest.of(0, 12)).getContent();
    }

    private User createDiscountedUser() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userService.createAdminUser(
                "discount_" + suffix, "discount_" + suffix + "@example.com", "password");
        userDiscountRepository.saveAndFlush(UserDiscount.builder()
                .userType(UserType.REGULAR)
                .productType(ProductType.TOOL)
                .discountPercentage(new BigDecimal("20"))
                .active(true)
                .createdAt(Instant.now())
                .build());
        return user;
    }

    @Test
    void findsByName() {
        assertThat(search("Дрель-шуруповёрт"))
                .extracting(ProductListDto::getName)
                .contains("Дрель-шуруповёрт аккумуляторный");
    }

    @Test
    void findsByNameIgnoringCase() {
        assertThat(search("дрель")).hasSize(1);
        assertThat(search("ДРЕЛЬ")).hasSize(1);
    }

    @Test
    void findsByWordPrefix() {
        // ввод короче слова, как у поиска с автодополнением
        assertThat(search("перфораторSDS"))
                .extracting(ProductListDto::getName)
                .contains("ПерфораторSDS-plus 800 Вт");
    }

    @Test
    void findsByDescription() {
        assertThat(search("кейс"))
                .extracting(ProductListDto::getName)
                .contains("ПерфораторSDS-plus 800 Вт");
    }

    @Test
    void findsBySkuPrefix() {
        assertThat(search("TEPL-3KW"))
                .extracting(ProductListDto::getName)
                .contains("Тепловая пушка 3 кВт 220В");
    }

    @Test
    void inactiveProductIsNotInSearch() {
        save("Неактивныйперфоратор", "INACTIVE-1", "скрытая позиция", false);

        assertThat(search("неактивныйперфоратор")).isEmpty();
    }

    @Test
    void allWordsMustMatch() {
        assertThat(search("тепловая пушка")).hasSize(1);
        assertThat(search("тепловая перфоратор")).isEmpty();
    }

    @Test
    void punctuationDoesNotBreakSearch() {
        assertThat(search("дрель & перфоратор | \"тепловая\"")).isEmpty();
        assertThat(search("3 кВт 220В")).hasSize(1);
    }

    @Test
    void garbageInputReturnsNoResults() {
        assertThat(search("%%%")).isEmpty();
        assertThat(search("   ")).isEmpty();
        assertThat(search(null)).isEmpty();
    }

    @Test
    void resultsAreOrderedByAvailabilityThenSelectedSort() {
        save("А-сортест-нет-в-наличии", "SORT-OUT", "сортест", true,
                ProductAvailability.OUT_OF_STOCK);
        save("Б-сортест-под-заказ", "SORT-ON", "сортест", true,
                ProductAvailability.ON_ORDER);
        save("Г-сортест-в-наличии", "SORT-IN-2", "сортест", true,
                ProductAvailability.IN_STOCK);
        save("В-сортест-в-наличии", "SORT-IN-1", "сортест", true,
                ProductAvailability.IN_STOCK);

        List<ProductListDto> results = productService.searchWithDiscounts(
                "сортест", null,
                PageRequest.of(0, 12, productService.getSort("name_asc"))
        ).getContent();

        assertThat(results).extracting(ProductListDto::getName).containsExactly(
                "В-сортест-в-наличии",
                "Г-сортест-в-наличии",
                "Б-сортест-под-заказ",
                "А-сортест-нет-в-наличии");
    }

    @Test
    void discountsApplyToNonStockProductsInSearchAndHomeBlock() {
        User user = createDiscountedUser();
        save("Скидочный подзаказ", "DISC-ON", "скидка", true, ProductAvailability.ON_ORDER);
        save("Скидочный нетналичии", "DISC-OUT", "скидка", true, ProductAvailability.OUT_OF_STOCK);

        List<ProductListDto> searchResults = productService.searchWithDiscounts(
                "скидочный", user, PageRequest.of(0, 12)).getContent();

        assertThat(searchResults).hasSize(2);
        assertThat(searchResults).allMatch(ProductListDto::hasDiscount);
        assertThat(searchResults).extracting(ProductListDto::getName)
                .containsExactlyInAnyOrder("Скидочный подзаказ", "Скидочный нетналичии");
        assertThat(searchResults).allSatisfy(dto ->
                assertThat(dto.getDiscountedPrice()).isEqualByComparingTo("1200.00"));

        List<ProductListDto> homeBlock = productService.getDiscountedProducts(user, 12);

        assertThat(homeBlock).allMatch(ProductListDto::hasDiscount);
        assertThat(homeBlock).extracting(ProductListDto::getName)
                .contains("Скидочный подзаказ", "Скидочный нетналичии");
    }

    @Test
    void ginIndexExists() {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_product_search_vector'",
                Integer.class);

        assertThat(count).isEqualTo(1);
    }

    @Test
    void searchVectorIsFilledByDatabase() {
        String vector = jdbc.queryForObject(
                "SELECT search_vector::text FROM product WHERE search_vector IS NOT NULL LIMIT 1",
                String.class);

        assertThat(vector).isNotNull();
        assertThat(vector).contains("дрел");
    }
}
