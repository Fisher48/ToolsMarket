package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.models.*;
import ru.fisher.ToolsMarket.repository.AttributeRepository;
import ru.fisher.ToolsMarket.repository.ProductAttributeValueRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.attribute.AttributeMatcher;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryProvisioner;

import java.util.*;

/**
 * Переносит значения характеристик на атрибуты текущих категорий товара.
 * <p>
 * Импорт кладёт новый товар в «Прочие», и значения висят на атрибутах «Прочие». После ручного переноса в другую
 * категорию форма характеристик этих значений не видит, а её сохранение удаляет все значения товара.
 * Перенос запускается только отдельной кнопкой: форма характеристик его сама не вызывает.
 */
@Service
@RequiredArgsConstructor
public class AttributeRemapService {

    /** @param moved значения, перевешенные на атрибут текущей категории; @param dropped отброшены, там уже есть значение */
    public record Result(int moved, int dropped, int removedAttributes) {
        public boolean nothingToDo() {
            return moved == 0 && dropped == 0;
        }
    }

    private final ProductRepository productRepository;
    private final ProductAttributeValueRepository valueRepository;
    private final AttributeRepository attributeRepository;

    /** Сколько значений товара висит на атрибутах категорий, в которых товар не лежит. */
    @Transactional(readOnly = true)
    public long countForeignValues(Long productId) {
        Set<Long> own = new HashSet<>(productRepository.findCategoryIdsByProductId(productId));
        if (own.isEmpty()) {
            return 0;
        }
        return valueRepository.findWithAttributeByProductId(productId).stream()
                .filter(v -> !own.contains(v.getAttribute().getCategory().getId()))
                .count();
    }

    /**
     * Для каждого «чужого» значения ищет атрибут в текущих категориях товара по правилам импорта
     * ({@link AttributeMatcher}); не нашёл, создаёт его в первой по id категории товара.
     * Если у товара по этому атрибуту уже есть непустое значение, оно остаётся, а «чужое» отбрасывается.
     * Атрибуты «Прочие», на которые не осталось значений, удаляются; атрибуты других категорий не трогаются.
     */
    @Transactional
    public Result remap(Long productId, Long userId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ValidationException("Товар не найден"));
        List<Category> categories = product.getCategories().stream()
                .sorted(Comparator.comparing(Category::getId))
                .toList();
        if (categories.isEmpty()) {
            return new Result(0, 0, 0);
        }
        Set<Long> ownIds = new HashSet<>();
        categories.forEach(c -> ownIds.add(c.getId()));

        List<ProductAttributeValue> foreign = product.getAttributeValues().stream()
                .filter(v -> !ownIds.contains(v.getAttribute().getCategory().getId()))
                .toList();
        if (foreign.isEmpty()) {
            return new Result(0, 0, 0);
        }

        List<Attribute> ownAttributes = new ArrayList<>(attributeRepository.findByCategoryIds(new ArrayList<>(ownIds)));
        Category target = categories.get(0);
        int sortOrder = attributeRepository.findMaxSortOrderByCategoryId(target.getId());
        Map<Long, ProductAttributeValue> byAttribute = new HashMap<>();
        for (ProductAttributeValue v : product.getAttributeValues()) {
            if (ownIds.contains(v.getAttribute().getCategory().getId())) {
                byAttribute.put(v.getAttribute().getId(), v);
            }
        }

        Set<Long> foreignAttributeIds = new HashSet<>();
        int moved = 0;
        int dropped = 0;
        for (ProductAttributeValue value : foreign) {
            Attribute old = value.getAttribute();
            foreignAttributeIds.add(old.getId());
            Attribute match = AttributeMatcher.find(ownAttributes, old.getName(), old.getUnit()).orElse(null);
            if (match == null) {
                match = attributeRepository.save(Attribute.builder()
                        .name(old.getName())
                        .unit(old.getUnit())
                        .type(AttributeType.STRING)
                        .category(target)
                        .sortOrder(++sortOrder)
                        .build());
                ownAttributes.add(match);
            }
            ProductAttributeValue present = byAttribute.get(match.getId());
            if (present == null) {
                value.setAttribute(match);
                value.setSortOrder(match.getSortOrder());
                byAttribute.put(match.getId(), value);
                moved++;
            } else if (present.getValue() == null || present.getValue().isBlank()) {
                present.setValue(value.getValue());
                product.getAttributeValues().remove(value);
                moved++;
            } else {
                product.getAttributeValues().remove(value);
                dropped++;
            }
        }
        product.setUpdatedByUserId(userId);
        productRepository.saveAndFlush(product);

        int removed = attributeRepository.deleteUnusedInCategory(
                new ArrayList<>(foreignAttributeIds), CategoryProvisioner.OTHER_TITLE);
        return new Result(moved, dropped, removed);
    }
}
