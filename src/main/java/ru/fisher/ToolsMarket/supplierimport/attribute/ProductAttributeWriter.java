package ru.fisher.ToolsMarket.supplierimport.attribute;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.models.*;
import ru.fisher.ToolsMarket.repository.AttributeRepository;
import ru.fisher.ToolsMarket.supplierimport.model.SpecValue;

import java.util.*;

/**
 * Записывает характеристики товара. Атрибуты привязаны к категории, поэтому берутся (и при необходимости
 * создаются) в той категории, где реально лежит товар: листовой или «Прочие».
 * <p>
 * Значения других атрибутов товара не удаляются. Изменения зеркалятся в {@code product.getAttributeValues()},
 * чтобы cascade и orphanRemoval у Product видели их; сохраняет товар вызывающий код.
 */
@Component
@RequiredArgsConstructor
public class ProductAttributeWriter {

    static final int MAX_VALUE_LENGTH = 1024;

    public enum Mode {
        /** Новое значение заменяет прежнее. */
        REPLACE,
        /** Пишем только туда, где значения ещё нет или оно пустое; ручные правки не трогаем. */
        FILL_EMPTY,
        /**
         * Как FILL_EMPTY, но новые атрибуты не создаются: заполняются только пустые значения атрибутов,
         * которые уже есть в категории. Для существующих товаров, чью структуру характеристик не меняем.
         */
        FILL_EXISTING_ATTRIBUTES
    }

    private final AttributeRepository attributeRepository;

    /** @return сколько значений создано или изменено */
    @Transactional
    public int write(Product product, Category category, List<SpecValue> specs, Mode mode) {
        if (specs == null || specs.isEmpty()) {
            return 0;
        }
        List<Attribute> attributes = new ArrayList<>(attributeRepository.findByCategoryIdOrderBySortOrder(category.getId()));
        int sortOrder = attributes.stream()
                .mapToInt(a -> a.getSortOrder() == null ? 0 : a.getSortOrder())
                .max().orElse(0);
        Set<Long> usedAttributeIds = new HashSet<>();
        int changes = 0;

        for (SpecValue spec : specs) {
            if (spec == null || spec.name() == null || spec.name().isBlank()
                    || spec.value() == null || spec.value().isBlank()) {
                continue;
            }
            Attribute attribute = AttributeMatcher.find(attributes, spec.name(), spec.unit()).orElse(null);
            if (attribute == null) {
                if (mode == Mode.FILL_EXISTING_ATTRIBUTES) {
                    continue;
                }
                attribute = createAttribute(category, attributes, spec, ++sortOrder);
            }
            // Две характеристики карточки легли на один атрибут: первая побеждает, пара (товар, атрибут) уникальна.
            if (!usedAttributeIds.add(attribute.getId())) {
                continue;
            }
            changes += putValue(product, attribute, truncate(spec.value().trim()), mode);
        }
        return changes;
    }

    /**
     * Создаёт атрибут, не нарушая уникальность {@code (category_id, name)}. Если такое имя уже есть с другой
     * единицей, единица добавляется в имя: «Габариты без упаковки (см)». Unit существующего атрибута не меняется.
     */
    private Attribute createAttribute(Category category, List<Attribute> attributes, SpecValue spec, int sortOrder) {
        String name = spec.name().trim();
        String unit = blankToNull(spec.unit());
        String foldedName = AttributeMatcher.fold(name);
        boolean sameNameExists = attributes.stream()
                .anyMatch(a -> AttributeMatcher.fold(a.getName()).equals(foldedName));
        if (sameNameExists && unit != null) {
            name = attributeNameWithUnit(name, unit);
        }
        Attribute attribute = attributeRepository.save(Attribute.builder()
                .name(name)
                .unit(unit)
                .type(AttributeType.STRING)
                .category(category)
                .sortOrder(sortOrder)
                .build());
        attributes.add(attribute);
        return attribute;
    }

    private static String attributeNameWithUnit(String name, String unit) {
        return unit.startsWith("(") && unit.endsWith(")")
                ? name + " " + unit
                : name + " (" + unit + ")";
    }

    private int putValue(Product product, Attribute attribute, String value, Mode mode) {
        ProductAttributeValue current = findValue(product, attribute);
        if (current == null) {
            product.getAttributeValues().add(ProductAttributeValue.builder()
                    .product(product)
                    .attribute(attribute)
                    .value(value)
                    .sortOrder(attribute.getSortOrder())
                    .build());
            return 1;
        }
        boolean overwrite = mode == Mode.REPLACE
                ? !Objects.equals(current.getValue(), value)
                : current.getValue() == null || current.getValue().isBlank();
        if (overwrite) {
            current.setValue(value);
            return 1;
        }
        return 0;
    }

    private static ProductAttributeValue findValue(Product product, Attribute attribute) {
        for (ProductAttributeValue v : product.getAttributeValues()) {
            if (v.getAttribute() != null && Objects.equals(v.getAttribute().getId(), attribute.getId())) {
                return v;
            }
        }
        return null;
    }

    private static String truncate(String value) {
        return value.length() > MAX_VALUE_LENGTH ? value.substring(0, MAX_VALUE_LENGTH) : value;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
