package ru.fisher.ToolsMarket.supplierimport.attribute;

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
import ru.fisher.ToolsMarket.supplierimport.attribute.ProductAttributeWriter.Mode;
import ru.fisher.ToolsMarket.supplierimport.model.SpecValue;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class ProductAttributeWriterTest {

    @Autowired
    private ProductAttributeWriter writer;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private AttributeRepository attributes;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager em;

    private Category category() {
        Category c = new Category();
        c.setName("Импорттест характеристики");
        c.setTitle("importtest_specs");
        return categories.save(c);
    }

    private Product product(Category category) {
        Product p = new Product();
        p.setSku("IMPORTTEST-W1");
        p.setName("Товар для характеристик");
        p.setTitle("importtest-w1");
        p.setPrice(BigDecimal.TEN);
        p.getCategories().add(category);
        em.persist(p);
        return p;
    }

    private Attribute attribute(Category category, String name, String unit, int sortOrder) {
        return attributes.save(Attribute.builder()
                .name(name).unit(unit).type(AttributeType.STRING).category(category).sortOrder(sortOrder).build());
    }

    private int valuesInDb(Product product) {
        em.flush();
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_attribute_values WHERE product_id = ?", Integer.class, product.getId());
    }

    private static String valueOf(Product product, Attribute attribute) {
        return product.getAttributeValues().stream()
                .filter(v -> v.getAttribute().getId().equals(attribute.getId()))
                .map(ProductAttributeValue::getValue)
                .findFirst().orElse(null);
    }

    @Test
    void createsAttributesInProductCategoryWithUnitAndSortOrder() {
        Category category = category();
        Product product = product(category);

        int changes = writer.write(product, category,
                List.of(new SpecValue("Вес", "кг", "2,5"), new SpecValue("Материал", null, "сталь")), Mode.REPLACE);

        List<Attribute> created = attributes.findByCategoryIdOrderBySortOrder(category.getId());
        assertThat(changes).isEqualTo(2);
        assertThat(created).extracting(Attribute::getName).containsExactly("Вес", "Материал");
        assertThat(created).extracting(Attribute::getUnit).containsExactly("кг", null);
        assertThat(created).extracting(Attribute::getSortOrder).containsExactly(1, 2);
        assertThat(created).extracting(Attribute::getType).containsOnly(AttributeType.STRING);
        assertThat(created).extracting(a -> a.isFilterable() || a.isRequired()).containsOnly(false);
        assertThat(valuesInDb(product)).isEqualTo(2);
    }

    @Test
    void reusesExistingAttributeThatKeepsUnitInName() {
        Category category = category();
        Attribute existing = attribute(category, "Вес, кг", null, 5);
        Product product = product(category);

        int changes = writer.write(product, category, List.of(new SpecValue("Вес", "кг", "3")), Mode.REPLACE);

        assertThat(changes).isEqualTo(1);
        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId())).hasSize(1);
        assertThat(valueOf(product, existing)).isEqualTo("3");
    }

    @Test
    void reusesExistingAttributeWhenUnitDiffersOnlyInFormatting() {
        Category category = category();
        Attribute capacity = attribute(category, "Емкость аккумулятора", "А*ч", 1);
        Product product = product(category);

        int changes = writer.write(product, category,
                List.of(new SpecValue("Емкость аккумулятора", "Ач", "2")), Mode.REPLACE);

        assertThat(changes).isEqualTo(1);
        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId())).hasSize(1);
        assertThat(valueOf(product, capacity)).isEqualTo("2");
    }

    @Test
    void createsSeparateAttributeWhenUnitsReallyDiffer() {
        Category category = category();
        Attribute millimeters = attribute(category, "Габариты без упаковки", "мм", 1);
        Product product = product(category);

        int changes = writer.write(product, category,
                List.of(new SpecValue("Габариты без упаковки", "см", "42х19х20,5")), Mode.REPLACE);

        List<Attribute> all = attributes.findByCategoryIdOrderBySortOrder(category.getId());
        Attribute centimeters = all.stream()
                .filter(a -> a.getName().equals("Габариты без упаковки (см)"))
                .findFirst().orElseThrow();

        assertThat(changes).isEqualTo(1);
        assertThat(all).hasSize(2);
        assertThat(millimeters.getUnit()).isEqualTo("мм");
        assertThat(centimeters.getUnit()).isEqualTo("см");
        assertThat(valueOf(product, centimeters)).isEqualTo("42х19х20,5");
        assertThat(valueOf(product, millimeters)).isNull();
    }

    @Test
    void doesNotDoubleParenthesesWhenIncomingUnitHasThem() {
        Category category = category();
        attribute(category, "Габариты без упаковки", "мм", 1);
        Product product = product(category);

        writer.write(product, category,
                List.of(new SpecValue("Габариты без упаковки", "(ДхШхВ, см)", "42х19х20,5")), Mode.REPLACE);

        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId()))
                .extracting(Attribute::getName)
                .contains("Габариты без упаковки (ДхШхВ, см)")
                .doesNotContain("Габариты без упаковки ((ДхШхВ, см))");
    }

    @Test
    void secondRunWithDifferentUnitDoesNotCreateDuplicate() {
        Category category = category();
        attribute(category, "Габариты без упаковки", "мм", 1);
        Product product = product(category);
        List<SpecValue> specs = List.of(new SpecValue("Габариты без упаковки", "см", "42х19х20,5"));

        writer.write(product, category, specs, Mode.REPLACE);
        int second = writer.write(product, category, specs, Mode.REPLACE);

        assertThat(second).isZero();
        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId())).hasSize(2);
    }

    @Test
    void newAttributesContinueAfterExistingSortOrder() {
        Category category = category();
        attribute(category, "Цвет", null, 7);
        Product product = product(category);

        writer.write(product, category, List.of(new SpecValue("Вес", "кг", "1")), Mode.REPLACE);

        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId()))
                .extracting(Attribute::getName, Attribute::getSortOrder)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Цвет", 7), org.assertj.core.groups.Tuple.tuple("Вес", 8));
    }

    @Test
    void secondRunWithSameDataChangesNothing() {
        Category category = category();
        Product product = product(category);
        List<SpecValue> specs = List.of(new SpecValue("Вес", "кг", "2,5"));

        writer.write(product, category, specs, Mode.REPLACE);
        int second = writer.write(product, category, specs, Mode.REPLACE);

        assertThat(second).isZero();
        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId())).hasSize(1);
        assertThat(valuesInDb(product)).isEqualTo(1);
    }

    @Test
    void replaceModeUpdatesChangedValue() {
        Category category = category();
        Attribute weight = attribute(category, "Вес", "кг", 1);
        Product product = product(category);
        writer.write(product, category, List.of(new SpecValue("Вес", "кг", "2,5")), Mode.REPLACE);

        int changes = writer.write(product, category, List.of(new SpecValue("Вес", "кг", "3,0")), Mode.REPLACE);

        assertThat(changes).isEqualTo(1);
        assertThat(valueOf(product, weight)).isEqualTo("3,0");
    }

    @Test
    void fillEmptyModeKeepsExistingValuesAndFillsBlankOnes() {
        Category category = category();
        Attribute weight = attribute(category, "Вес", "кг", 1);
        Attribute color = attribute(category, "Цвет", null, 2);
        Product product = product(category);
        writer.write(product, category, List.of(new SpecValue("Вес", "кг", "2,5")), Mode.REPLACE);
        product.getAttributeValues().add(ProductAttributeValue.builder()
                .product(product).attribute(color).value(" ").sortOrder(2).build());

        int changes = writer.write(product, category,
                List.of(new SpecValue("Вес", "кг", "9"), new SpecValue("Цвет", null, "красный")), Mode.FILL_EMPTY);

        assertThat(changes).isEqualTo(1);
        assertThat(valueOf(product, weight)).isEqualTo("2,5");
        assertThat(valueOf(product, color)).isEqualTo("красный");
    }

    @Test
    void doesNotTouchValuesOfOtherAttributes() {
        Category category = category();
        Attribute foreign = attribute(category, "Ручное поле", null, 1);
        Product product = product(category);
        product.getAttributeValues().add(ProductAttributeValue.builder()
                .product(product).attribute(foreign).value("вручную").sortOrder(1).build());

        writer.write(product, category, List.of(new SpecValue("Вес", "кг", "1")), Mode.REPLACE);

        assertThat(valueOf(product, foreign)).isEqualTo("вручную");
        assertThat(valuesInDb(product)).isEqualTo(2);
    }

    @Test
    void twoSpecsMappedToOneAttributeWriteOnlyTheFirst() {
        Category category = category();
        Product product = product(category);

        int changes = writer.write(product, category,
                List.of(new SpecValue("Вес", "кг", "1"), new SpecValue("Вес", "кг", "2")), Mode.REPLACE);

        assertThat(changes).isEqualTo(1);
        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId())).hasSize(1);
        assertThat(product.getAttributeValues()).extracting(ProductAttributeValue::getValue).containsExactly("1");
    }

    @Test
    void truncatesVeryLongValuesAndSkipsBlankOnes() {
        Category category = category();
        Product product = product(category);

        int changes = writer.write(product, category, List.of(
                new SpecValue("Описание", null, "я".repeat(2000)),
                new SpecValue("Пусто", null, "  "),
                new SpecValue(" ", null, "значение")), Mode.REPLACE);

        assertThat(changes).isEqualTo(1);
        assertThat(product.getAttributeValues()).hasSize(1);
        assertThat(product.getAttributeValues().iterator().next().getValue()).hasSize(ProductAttributeWriter.MAX_VALUE_LENGTH);
    }

    @Test
    void fillExistingAttributesModeNeverCreatesAttributes() {
        Category category = category();
        Attribute weight = attribute(category, "Вес", "кг", 1);
        Product product = product(category);

        int changes = writer.write(product, category,
                List.of(new SpecValue("Вес", "кг", "2,5"), new SpecValue("Цвет", null, "красный")),
                Mode.FILL_EXISTING_ATTRIBUTES);

        assertThat(changes).isEqualTo(1);
        assertThat(attributes.findByCategoryIdOrderBySortOrder(category.getId())).hasSize(1);
        assertThat(valueOf(product, weight)).isEqualTo("2,5");
    }

    @Test
    void fillExistingAttributesModeKeepsFilledValues() {
        Category category = category();
        Attribute weight = attribute(category, "Вес", "кг", 1);
        Product product = product(category);
        product.getAttributeValues().add(ProductAttributeValue.builder()
                .product(product).attribute(weight).value("вручную").sortOrder(1).build());

        int changes = writer.write(product, category, List.of(new SpecValue("Вес", "кг", "9")), Mode.FILL_EXISTING_ATTRIBUTES);

        assertThat(changes).isZero();
        assertThat(valueOf(product, weight)).isEqualTo("вручную");
    }

    @Test
    void emptySpecsDoNothing() {
        Category category = category();
        Product product = product(category);

        assertThat(writer.write(product, category, List.of(), Mode.REPLACE)).isZero();
        assertThat(writer.write(product, category, null, Mode.REPLACE)).isZero();
    }
}
