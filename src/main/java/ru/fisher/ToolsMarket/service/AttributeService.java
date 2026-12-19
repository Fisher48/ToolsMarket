package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.dto.AttributeOrderDto;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.models.Attribute;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAttributeValue;
import ru.fisher.ToolsMarket.repository.AttributeRepository;
import ru.fisher.ToolsMarket.repository.ProductAttributeValueRepository;

import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class AttributeService {
    private final AttributeRepository attributeRepository;
    private final ProductAttributeValueRepository valueRepository;

    public Optional<Attribute> findById(Long id) {
        return attributeRepository.findById(id);
    }

    public Attribute save(Attribute attribute) {
        return attributeRepository.save(attribute);
    }

    @Transactional
    public Attribute createAttribute(Attribute attribute) {
        Long categoryId = attribute.getCategory().getId();

        String name = attribute.getName() == null ? "" : attribute.getName().trim();
        if (attributeRepository.existsByNameAndCategoryId(name, categoryId)) {
            throw new ValidationException(
                    "Атрибут с именем '" + name + "' уже существует в этой категории");
        }
        attribute.setName(name);

        int maxSort = attributeRepository.findMaxSortOrderByCategoryId(categoryId);
        attribute.setSortOrder(maxSort + 1);

        return attributeRepository.save(attribute);
    }

    @Transactional
    public void deleteAttribute(Long attributeId) {
        Attribute attribute = attributeRepository.findById(attributeId)
                .orElseThrow(() -> new RuntimeException("Attribute not found"));

        Long categoryId = attribute.getCategory().getId();

        // удаляем значения
        valueRepository.deleteByAttributeId(attributeId);

        // удаляем сам атрибут
        attributeRepository.delete(attribute);

        // нормализуем порядок
        normalizeSortOrder(categoryId);
    }

    private void normalizeSortOrder(Long categoryId) {
        List<Attribute> attributes =
                attributeRepository.findByCategoryIdOrderBySortOrder(categoryId);

        for (int i = 0; i < attributes.size(); i++) {
            attributes.get(i).setSortOrder(i + 1);
        }
    }

    public void delete(Long id) {
        // Сначала удаляем значения атрибутов у товаров
        valueRepository.deleteByAttributeId(id);
        // Затем удаляем сам атрибут
        attributeRepository.deleteById(id);
    }

    public List<Attribute> getAttributesByCategory(Long categoryId) {
        return attributeRepository.findByCategoryIdOrderBySortOrder(categoryId);
    }

    public List<Attribute> getFilterableAttributesByCategory(Long categoryId) {
        return attributeRepository.findByCategoryIdAndFilterableTrueOrderBySortOrder(categoryId);
    }

    public List<Attribute> getRequiredAttributesByCategory(Long categoryId) {
        return attributeRepository.findByCategoryIdAndRequiredTrue(categoryId);
    }

    @Transactional
    public void saveProductAttributes(Product product, Map<Long, String> attributeValues) {
        Map<Long, String> submittedValues = attributeValues == null ? Map.of() : attributeValues;
        log.info("Saving attributes for product {}: {}", product.getId(), submittedValues);

        Set<Category> categories = product.getCategories();
        Set<Long> categoryIds = categories == null ? Set.of() : categories.stream()
                .filter(Objects::nonNull)
                .map(Category::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (categoryIds.isEmpty()) {
            boolean hasValues = submittedValues.values().stream()
                    .anyMatch(v -> v != null && !v.trim().isEmpty());
            if (hasValues) {
                log.warn("Product {} has no categories; refusing to save attributes {}", product.getId(), submittedValues);
                throw new ValidationException("Нельзя сохранить характеристики: у товара не выбраны категории");
            }
            log.warn("Product {} has no categories; attributes are left unchanged", product.getId());
            return;
        }

        List<Attribute> ownAttributes = attributeRepository.findByCategoryIds(new ArrayList<>(categoryIds));
        Map<Long, Attribute> ownById = new LinkedHashMap<>();
        for (Attribute attribute : ownAttributes == null ? List.<Attribute>of() : ownAttributes) {
            if (attribute != null && attribute.getId() != null) {
                ownById.putIfAbsent(attribute.getId(), attribute);
            }
        }

        // Обязательные атрибуты проверяем только среди атрибутов текущих категорий.
        for (Attribute requiredAttr : ownById.values()) {
            if (!requiredAttr.isRequired()) {
                continue;
            }
            String value = submittedValues.get(requiredAttr.getId());
            if (value == null || value.trim().isEmpty()) {
                throw new ValidationException("Обязательный атрибут '" + requiredAttr.getName() + "' не заполнен");
            }
        }

        Map<Long, String> valuesToSave = new LinkedHashMap<>();
        for (Map.Entry<Long, String> entry : submittedValues.entrySet()) {
            String rawValue = entry.getValue();
            if (rawValue == null || rawValue.trim().isEmpty()) {
                continue;
            }
            Long attributeId = entry.getKey();
            if (attributeId == null) {
                log.warn("Ignoring attribute value without attributeId for product {}", product.getId());
                continue;
            }
            Attribute attribute = ownById.get(attributeId);
            if (attribute == null) {
                log.warn("Ignoring attribute {} for product {}: it does not belong to product categories {}",
                        attributeId, product.getId(), categoryIds);
                continue;
            }
            valuesToSave.put(attributeId, rawValue.trim());
        }

        // Убираем из уже загруженной managed-коллекции только свои старые значения:
        // иначе orphanRemoval/уникальность увидят устаревшие сущности после bulk-delete.
        Set<ProductAttributeValue> currentValues = product.getAttributeValues();
        boolean syncCollection = currentValues != null && Hibernate.isInitialized(currentValues);
        if (syncCollection) {
            List<ProductAttributeValue> staleOwn = currentValues.stream()
                    .filter(v -> v != null
                            && v.getAttribute() != null
                            && v.getAttribute().getId() != null
                            && ownById.containsKey(v.getAttribute().getId()))
                    .toList();
            staleOwn.forEach(currentValues::remove);
        }

        // Удаляем старые значения только текущих категорий; чужие значения не трогаем.
        int deleted = valueRepository.deleteByProductIdAndAttributeCategoryIds(product.getId(), categoryIds);
        log.info("Deleted {} attribute values of product {} own categories {}", deleted, product.getId(), categoryIds);

        // Сохраняем новые значения только для атрибутов текущих категорий.
        for (Map.Entry<Long, String> entry : valuesToSave.entrySet()) {
            Attribute attribute = ownById.get(entry.getKey());
            ProductAttributeValue value = ProductAttributeValue.builder()
                    .product(product)
                    .attribute(attribute)
                    .value(entry.getValue())
                    .sortOrder(attribute.getSortOrder() == null ? 0 : attribute.getSortOrder())
                    .build();

            valueRepository.save(value);
            if (syncCollection) {
                currentValues.add(value);
            }
            log.info("Saved attribute value: {} = {}", attribute.getName(), entry.getValue());
        }
    }

    public Map<Attribute, String> getProductAttributes(Product product) {
        return valueRepository.findByProductIdOrderBySortOrder(product.getId()).stream()
                .collect(Collectors.toMap(
                        ProductAttributeValue::getAttribute,
                        ProductAttributeValue::getValue,
                        (v1, v2) -> v1, // merge function - берем первое значение при дубликатах
                        LinkedHashMap::new // сохраняем порядок сортировки
                ));
    }

    public List<ProductAttributeValue> getProductAttributeValues(Product product) {
        return valueRepository.findByProductIdOrderBySortOrder(product.getId());
    }

    public List<Attribute> getAttributesForProduct(Product product) {
        Set<Long> categoryIds = product.getCategories().stream()
                .map(Category::getId)
                .collect(Collectors.toSet());

        return attributeRepository.findByCategoryIds(new ArrayList<>(categoryIds));
    }

    public Map<Long, List<String>> getFilterOptionsForCategories(List<Long> categoryIds) {
        List<Attribute> filterableAttributes = attributeRepository.findByCategoryIds(categoryIds).stream()
                .filter(Attribute::isFilterable)
                .toList();

        Map<Long, List<String>> filterOptions = new HashMap<>();

        for (Attribute attribute : filterableAttributes) {
            List<String> distinctValues = valueRepository.findDistinctValuesByAttributeId(attribute.getId());
            filterOptions.put(attribute.getId(), distinctValues);
        }

        return filterOptions;
    }

    @Transactional
    public void updateSortOrder(List<AttributeOrderDto> orderData) {

        Map<Long, Integer> orderMap = orderData.stream()
                .collect(Collectors.toMap(
                        AttributeOrderDto::getId,
                        AttributeOrderDto::getSortOrder
                ));

        List<Attribute> attributes =
                attributeRepository.findAllById(orderMap.keySet());

        for (Attribute attribute : attributes) {
            attribute.setSortOrder(orderMap.get(attribute.getId()));
        }
    }
}
