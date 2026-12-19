package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.context.ContextConfiguration;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.models.*;
import ru.fisher.ToolsMarket.repository.AttributeRepository;
import ru.fisher.ToolsMarket.repository.ProductAttributeValueRepository;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class AttributeServiceTest {

    @Mock
    private AttributeRepository attributeRepository;

    @Mock
    private ProductAttributeValueRepository valueRepository;

    @InjectMocks
    private AttributeService attributeService;

    private Category category;
    private Product product;
    private Attribute requiredAttribute;
    private Attribute optionalAttribute;

    @BeforeEach
    void setUp() {
        category = Category.builder()
                .id(1L)
                .name("Электроинструменты")
                .build();

        product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .categories(Set.of(category))
                .build();
        product.setAttributeValues(new LinkedHashSet<>());

        requiredAttribute = Attribute.builder()
                .id(1L)
                .name("Мощность")
                .type(AttributeType.NUMBER)
                .unit("Вт")
                .required(true)
                .category(category)
                .sortOrder(1)
                .build();

        optionalAttribute = Attribute.builder()
                .id(2L)
                .name("Цвет")
                .type(AttributeType.STRING)
                .required(false)
                .category(category)
                .sortOrder(2)
                .build();
    }

    @Test
    void saveProductAttributes_WithValidData_ShouldSaveValues() {
        // Arrange
        Map<Long, String> attributeValues = Map.of(
                1L, "850",
                2L, "Черный"
        );

        when(attributeRepository.findByCategoryIds(List.of(1L)))
                .thenReturn(List.of(requiredAttribute, optionalAttribute));

        // Act
        attributeService.saveProductAttributes(product, attributeValues);

        // Assert
        verify(valueRepository).deleteByProductIdAndAttributeCategoryIds(1L, Set.of(1L));
        verify(valueRepository, never()).deleteByProductId(any());
        verify(valueRepository, times(2)).save(any(ProductAttributeValue.class));
    }

    @Test
    void saveProductAttributes_WithMissingRequiredAttribute_ShouldThrowException() {
        // Arrange
        Map<Long, String> attributeValues = Map.of(2L, "Черный"); // Только опциональный атрибут

        when(attributeRepository.findByCategoryIds(List.of(1L)))
                .thenReturn(List.of(requiredAttribute, optionalAttribute));

        // Act & Assert
        ValidationException exception = assertThrows(ValidationException.class,
                () -> attributeService.saveProductAttributes(product, attributeValues));

        assertEquals("Обязательный атрибут 'Мощность' не заполнен", exception.getMessage());
        verify(valueRepository, never()).deleteByProductId(any());
        verify(valueRepository, never()).deleteByProductIdAndAttributeCategoryIds(any(), any());
        verify(valueRepository, never()).save(any());
    }

    @Test
    void saveProductAttributes_WithEmptyRequiredValue_ShouldThrowException() {
        // Arrange
        Map<Long, String> attributeValues = Map.of(1L, ""); // Пустое значение для обязательного атрибута

        when(attributeRepository.findByCategoryIds(List.of(1L)))
                .thenReturn(List.of(requiredAttribute));

        // Act & Assert
        ValidationException exception = assertThrows(ValidationException.class,
                () -> attributeService.saveProductAttributes(product, attributeValues));

        assertEquals("Обязательный атрибут 'Мощность' не заполнен", exception.getMessage());
        verify(valueRepository, never()).deleteByProductIdAndAttributeCategoryIds(any(), any());
    }

    @Test
    void saveProductAttributes_IgnoresForeignAttributes() {
        when(attributeRepository.findByCategoryIds(List.of(1L)))
                .thenReturn(List.of(requiredAttribute));

        attributeService.saveProductAttributes(product, Map.of(1L, " 850 ", 99L, "чужое"));

        verify(valueRepository).deleteByProductIdAndAttributeCategoryIds(1L, Set.of(1L));
        ArgumentCaptor<ProductAttributeValue> captor = ArgumentCaptor.forClass(ProductAttributeValue.class);
        verify(valueRepository, times(1)).save(captor.capture());
        assertEquals(requiredAttribute, captor.getValue().getAttribute());
        assertEquals("850", captor.getValue().getValue());
        assertEquals(requiredAttribute.getSortOrder(), captor.getValue().getSortOrder());
    }

    @Test
    void saveProductAttributes_WithNoCategoriesAndValues_ShouldFailWithoutDeleting() {
        product.setCategories(Set.of());

        ValidationException exception = assertThrows(ValidationException.class,
                () -> attributeService.saveProductAttributes(product, Map.of(1L, "850")));

        assertEquals("Нельзя сохранить характеристики: у товара не выбраны категории", exception.getMessage());
        verifyNoInteractions(attributeRepository);
        verifyNoInteractions(valueRepository);
    }

    @Test
    void saveProductAttributes_WithNoCategoriesAndEmptyValues_ShouldDoNothing() {
        product.setCategories(Set.of());

        attributeService.saveProductAttributes(product, Map.of());

        verifyNoInteractions(attributeRepository);
        verifyNoInteractions(valueRepository);
    }

    @Test
    void saveProductAttributes_WithOnlyUnknownAttributeIds_ShouldDeleteOwnValuesButNotSaveUnknown() {
        when(attributeRepository.findByCategoryIds(List.of(1L)))
                .thenReturn(List.of(optionalAttribute));

        attributeService.saveProductAttributes(product, Map.of(99L, "чужое"));

        verify(valueRepository).deleteByProductIdAndAttributeCategoryIds(1L, Set.of(1L));
        verify(valueRepository, never()).save(any());
    }

    @Test
    void saveProductAttributes_ShouldSyncLoadedCollectionAndKeepForeignValue() {
        Category foreignCategory = Category.builder().id(7L).name("Чужие").build();
        Attribute foreignAttribute = Attribute.builder()
                .id(77L)
                .name("Чужой")
                .type(AttributeType.STRING)
                .category(foreignCategory)
                .sortOrder(1)
                .build();
        ProductAttributeValue oldOwn = ProductAttributeValue.builder()
                .product(product)
                .attribute(optionalAttribute)
                .value("старое")
                .sortOrder(optionalAttribute.getSortOrder())
                .build();
        ProductAttributeValue foreignValue = ProductAttributeValue.builder()
                .product(product)
                .attribute(foreignAttribute)
                .value("чужое")
                .sortOrder(foreignAttribute.getSortOrder())
                .build();
        product.getAttributeValues().add(oldOwn);
        product.getAttributeValues().add(foreignValue);

        when(attributeRepository.findByCategoryIds(List.of(1L)))
                .thenReturn(List.of(optionalAttribute));

        attributeService.saveProductAttributes(product, Map.of(2L, "новое"));

        assertFalse(product.getAttributeValues().contains(oldOwn));
        assertTrue(product.getAttributeValues().contains(foreignValue));
        assertEquals(2, product.getAttributeValues().size());
        ArgumentCaptor<ProductAttributeValue> captor = ArgumentCaptor.forClass(ProductAttributeValue.class);
        verify(valueRepository).save(captor.capture());
        assertEquals(optionalAttribute, captor.getValue().getAttribute());
        assertEquals("новое", captor.getValue().getValue());
        assertTrue(product.getAttributeValues().contains(captor.getValue()));
    }

    @Test
    void getProductAttributes_ShouldReturnAttributesMap() {
        // Arrange
        ProductAttributeValue value1 = ProductAttributeValue.builder()
                .attribute(requiredAttribute)
                .value("850")
                .build();

        ProductAttributeValue value2 = ProductAttributeValue.builder()
                .attribute(optionalAttribute)
                .value("Черный")
                .build();

        when(valueRepository.findByProductIdOrderBySortOrder(1L))
                .thenReturn(List.of(value1, value2));

        // Act
        Map<Attribute, String> result = attributeService.getProductAttributes(product);

        // Assert
        assertEquals(2, result.size());
        assertEquals("850", result.get(requiredAttribute));
        assertEquals("Черный", result.get(optionalAttribute));
    }

    @Test
    void getAttributesForProduct_WithMultipleCategories_ShouldReturnAllAttributes() {
        // Arrange
        Category category2 = Category.builder().id(2L).name("Дрели").build();
        product.setCategories(Set.of(category, category2));

        Attribute attribute2 = Attribute.builder()
                .id(3L)
                .name("Тип патрона")
                .category(category2)
                .build();

        when(attributeRepository.findByCategoryIds(List.of(1L, 2L)))
                .thenReturn(List.of(requiredAttribute, optionalAttribute, attribute2));

        // Act
        List<Attribute> result = attributeService.getAttributesForProduct(product);

        // Assert
        assertEquals(3, result.size());
        assertTrue(result.contains(requiredAttribute));
        assertTrue(result.contains(optionalAttribute));
        assertTrue(result.contains(attribute2));
    }

    @Test
    void deleteAttribute_ShouldDeleteValuesAndAttribute() {
        // Act
        attributeService.delete(1L);

        // Assert
        verify(valueRepository).deleteByAttributeId(1L);
        verify(attributeRepository).deleteById(1L);
    }

    @Test
    void createAttribute_WithDuplicateNameInCategory_ShouldThrowException() {
        // Arrange
        Attribute duplicate = Attribute.builder()
                .name("Мощность")
                .type(AttributeType.STRING)
                .category(category)
                .build();

        when(attributeRepository.existsByNameAndCategoryId("Мощность", 1L))
                .thenReturn(true);

        // Act & Assert
        ValidationException exception = assertThrows(ValidationException.class,
                () -> attributeService.createAttribute(duplicate));

        assertEquals("Атрибут с именем 'Мощность' уже существует в этой категории",
                exception.getMessage());
        verify(attributeRepository, never()).save(any());
    }

    @Test
    void createAttribute_TrimmedNameDuplicatesExisting_ShouldThrowException() {
        // "Мощность " (с хвостовым пробелом) — это тот же атрибут, что "Мощность"
        Attribute duplicate = Attribute.builder()
                .name("Мощность ")
                .type(AttributeType.STRING)
                .category(category)
                .build();

        when(attributeRepository.existsByNameAndCategoryId("Мощность", 1L))
                .thenReturn(true);

        ValidationException exception = assertThrows(ValidationException.class,
                () -> attributeService.createAttribute(duplicate));

        assertEquals("Атрибут с именем 'Мощность' уже существует в этой категории",
                exception.getMessage());
    }

    @Test
    void createAttribute_WithUniqueName_ShouldTrimNameAndSave() {
        // Arrange
        Attribute attribute = Attribute.builder()
                .name("  Напряжение  ")
                .type(AttributeType.STRING)
                .category(category)
                .required(true)
                .build();

        when(attributeRepository.existsByNameAndCategoryId("Напряжение", 1L))
                .thenReturn(false);
        when(attributeRepository.findMaxSortOrderByCategoryId(1L)).thenReturn(3);
        when(attributeRepository.save(attribute)).thenReturn(attribute);

        // Act
        Attribute result = attributeService.createAttribute(attribute);

        // Assert
        assertNull(result.getId()); // сохраняется тот же инстанс (id ещё не присвоен)
        assertEquals("Напряжение", result.getName());
        assertEquals(4, result.getSortOrder());
        verify(attributeRepository).save(attribute);
    }

    @Test
    void getFilterOptionsForCategories_ShouldReturnDistinctValues() {
        // Arrange
        List<Long> categoryIds = List.of(1L, 2L);

        Attribute filterableAttribute = Attribute.builder()
                .id(1L)
                .name("Цвет")
                .filterable(true)
                .build();

        when(attributeRepository.findByCategoryIds(categoryIds))
                .thenReturn(List.of(filterableAttribute));
        when(valueRepository.findDistinctValuesByAttributeId(1L))
                .thenReturn(List.of("Черный", "Красный", "Синий"));

        // Act
        Map<Long, List<String>> result = attributeService.getFilterOptionsForCategories(categoryIds);

        // Assert
        assertEquals(1, result.size());
        assertEquals(List.of("Черный", "Красный", "Синий"), result.get(1L));
    }
}