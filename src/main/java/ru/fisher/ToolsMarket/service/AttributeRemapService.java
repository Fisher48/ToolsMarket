package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.models.*;
import ru.fisher.ToolsMarket.repository.AttributeRepository;
import ru.fisher.ToolsMarket.repository.ProductAttributeValueRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.attribute.AttributeMatcher;
import ru.fisher.ToolsMarket.supplierimport.attribute.AttributeNaming;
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
@Slf4j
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

    /** Значения товара на атрибутах категорий, в которых товар не лежит. */
    @Transactional(readOnly = true)
    public List<ProductAttributeValue> findForeignValues(Long productId) {
        List<Long> ownCategoryIds = productRepository.findCategoryIdsByProductId(productId);
        if (ownCategoryIds == null || ownCategoryIds.isEmpty()) {
            return List.of();
        }
        Set<Long> own = new HashSet<>(ownCategoryIds);
        return valueRepository.findWithAttributeByProductId(productId).stream()
                .filter(v -> v != null && v.getAttribute() != null
                        && v.getAttribute().getCategory() != null
                        && !own.contains(v.getAttribute().getCategory().getId()))
                .sorted(Comparator
                        .comparing((ProductAttributeValue v) -> v.getAttribute().getCategory().getName(),
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(v -> v.getAttribute().getName(),
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(ProductAttributeValue::getId, Comparator.nullsLast(Long::compareTo)))
                .toList();
    }

    /** Сколько значений товара висит на атрибутах категорий, в которых товар не лежит. */
    @Transactional(readOnly = true)
    public long countForeignValues(Long productId) {
        return findForeignValues(productId).size();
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
        Set<Category> productCategories = product.getCategories();
        List<Category> categories = productCategories == null ? List.of() : productCategories.stream()
                .filter(Objects::nonNull)
                .filter(c -> c.getId() != null)
                .sorted(Comparator.comparing(Category::getId))
                .toList();
        if (categories.isEmpty()) {
            return new Result(0, 0, 0);
        }
        Set<Long> ownIds = new HashSet<>();
        categories.forEach(c -> ownIds.add(c.getId()));

        Set<ProductAttributeValue> productValues = product.getAttributeValues();
        if (productValues == null || productValues.isEmpty()) {
            return new Result(0, 0, 0);
        }
        List<ProductAttributeValue> foreign = productValues.stream()
                .filter(v -> v != null && v.getAttribute() != null
                        && v.getAttribute().getId() != null
                        && v.getAttribute().getCategory() != null
                        && !ownIds.contains(v.getAttribute().getCategory().getId()))
                .sorted(Comparator
                        .comparing((ProductAttributeValue v) -> v.getAttribute().getId())
                        .thenComparing(ProductAttributeValue::getId, Comparator.nullsLast(Long::compareTo)))
                .toList();
        if (foreign.isEmpty()) {
            return new Result(0, 0, 0);
        }

        List<Attribute> ownAttributes = new ArrayList<>(attributeRepository.findByCategoryIds(new ArrayList<>(ownIds)));
        ownAttributes.removeIf(Objects::isNull);
        Category target = categories.get(0);
        int sortOrder = attributeRepository.findMaxSortOrderByCategoryId(target.getId());
        Map<Long, Attribute> attributesById = new HashMap<>();
        for (Attribute attribute : ownAttributes) {
            if (attribute.getId() != null) {
                attributesById.putIfAbsent(attribute.getId(), attribute);
            }
        }
        Map<Long, ProductAttributeValue> byAttribute = new HashMap<>();
        for (ProductAttributeValue v : productValues) {
            if (v == null || v.getAttribute() == null || v.getAttribute().getId() == null
                    || v.getAttribute().getCategory() == null) {
                continue;
            }
            if (ownIds.contains(v.getAttribute().getCategory().getId())) {
                byAttribute.putIfAbsent(v.getAttribute().getId(), v);
            }
        }

        Set<Long> foreignAttributeIds = new HashSet<>();
        Map<Long, List<ProductAttributeValue>> candidatesByTarget = new LinkedHashMap<>();
        for (ProductAttributeValue value : foreign) {
            Attribute old = value.getAttribute();
            foreignAttributeIds.add(old.getId());
            Attribute match = AttributeMatcher.find(ownAttributes, old.getName(), old.getUnit()).orElse(null);
            if (match == null) {
                String newName = AttributeNaming.uniqueName(ownAttributes, old.getName(), old.getUnit());
                match = attributeRepository.save(Attribute.builder()
                        .name(newName)
                        .unit(blankToNull(old.getUnit()))
                        .type(old.getType() != null ? old.getType() : AttributeType.STRING)
                        .options(old.getOptions())
                        .category(target)
                        .sortOrder(++sortOrder)
                        .build());
                ownAttributes.add(match);
                attributesById.put(match.getId(), match);
                log.info("Remap product {}: created attribute '{}' (unit={}) in category '{}'",
                        productId, match.getName(), match.getUnit(), target.getId());
            }
            candidatesByTarget.computeIfAbsent(match.getId(), id -> new ArrayList<>()).add(value);
        }

        int moved = 0;
        int dropped = 0;
        for (Map.Entry<Long, List<ProductAttributeValue>> entry : candidatesByTarget.entrySet()) {
            Long targetAttributeId = entry.getKey();
            Attribute targetAttribute = attributesById.get(targetAttributeId);
            List<ProductAttributeValue> candidates = entry.getValue();
            candidates.sort(Comparator
                    .comparingInt((ProductAttributeValue v) -> valueLength(v.getValue())).reversed()
                    .thenComparing(v -> v.getAttribute().getId(), Comparator.nullsLast(Long::compareTo))
                    .thenComparing(ProductAttributeValue::getId, Comparator.nullsLast(Long::compareTo)));

            ProductAttributeValue present = byAttribute.get(targetAttributeId);
            boolean presentHasValue = present != null
                    && present.getValue() != null
                    && !present.getValue().isBlank();
            if (presentHasValue) {
                for (ProductAttributeValue candidate : candidates) {
                    productValues.remove(candidate);
                    dropped++;
                    log.warn("Remap product {}: attribute '{}' already has value, dropping foreign attribute '{}' ({})",
                            productId, targetAttribute.getName(), candidate.getAttribute().getName(),
                            candidate.getAttribute().getId());
                }
                continue;
            }

            ProductAttributeValue chosen = candidates.get(0);
            String chosenValue = chosen.getValue();
            if (present == null) {
                chosen.setAttribute(targetAttribute);
                chosen.setSortOrder(targetAttribute.getSortOrder() == null ? 0 : targetAttribute.getSortOrder());
                byAttribute.put(targetAttributeId, chosen);
                moved++;
            } else {
                present.setValue(chosenValue);
                productValues.remove(chosen);
                moved++;
            }
            for (int i = 1; i < candidates.size(); i++) {
                ProductAttributeValue candidate = candidates.get(i);
                productValues.remove(candidate);
                dropped++;
                log.warn("Remap product {}: multiple foreign values map to attribute '{}', dropping '{}' ({})",
                        productId, targetAttribute.getName(), candidate.getAttribute().getName(),
                        candidate.getAttribute().getId());
            }
        }
        product.setUpdatedByUserId(userId);
        productRepository.saveAndFlush(product);

        int removed = attributeRepository.deleteUnusedInCategory(
                new ArrayList<>(foreignAttributeIds), CategoryProvisioner.OTHER_TITLE);
        log.info("Remap product {}: moved={}, dropped={}, removedAttributes={}",
                productId, moved, dropped, removed);
        return new Result(moved, dropped, removed);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static int valueLength(String value) {
        return value == null ? 0 : value.trim().length();
    }
}
