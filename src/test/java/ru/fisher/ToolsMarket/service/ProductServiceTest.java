package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.web.server.ResponseStatusException;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductAdminDto;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductCreateDto;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductDto;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductUpdateDto;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.mapper.ProductMapperService;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductType;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private ProductMapperService productMapperService;

    @Mock
    private AttributeService attributeService;

    @InjectMocks
    private ProductService productService;

    @Test
    void saveWithAttributes_ShouldSaveProductAndAttributes() {
        // Arrange
        Product product = Product.builder()
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .build();

        Map<Long, String> attributeValues = Map.of(
                1L, "850",
                2L, "Черный"
        );

        Product savedProduct = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .build();

        when(productRepository.save(product)).thenReturn(savedProduct);

        // Act
        Product result = productService.saveWithAttributes(product, attributeValues);

        // Assert
        verify(productRepository).save(product);
        verify(attributeService).saveProductAttributes(savedProduct, attributeValues);
        assertEquals(savedProduct, result);
    }

    @Test
    void saveWithAttributes_WithNullAttributes_ShouldOnlySaveProduct() {
        // Arrange
        Product product = Product.builder()
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .build();

        Product savedProduct = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .build();

        when(productRepository.save(product)).thenReturn(savedProduct);

        // Act
        Product result = productService.saveWithAttributes(product, null);

        // Assert
        verify(productRepository).save(product);
        verify(attributeService, never()).saveProductAttributes(any(), any());
        assertEquals(savedProduct, result);
    }

    @Test
    void save_WithCategory_ShouldSetCategoryAndSave() {
        // Arrange
        ProductCreateDto dto = new ProductCreateDto();
        dto.setName("Дрель PRO");
        dto.setPrice(new BigDecimal("15000.00"));
        dto.setCategoryIds(List.of(1L));

        Category category1 = Category.builder().id(1L).name("Электроинструменты").build();

        Product product = Product.builder()
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .categories(new HashSet<>())
                .build();

        Product savedProduct = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .categories(Set.of(category1))
                .build();

        ProductDto expectedDto = new ProductDto();

        when(productMapperService.toEntity(dto)).thenReturn(product);
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category1));
        when(productRepository.save(any(Product.class))).thenReturn(savedProduct);
        when(productMapperService.toDto(savedProduct)).thenReturn(expectedDto);

        // Act
        ProductDto result = productService.save(dto);

        // Assert
        assertNotNull(result);
        verify(categoryRepository).findById(1L);
        verify(productRepository).save(product);
        assertEquals(1, product.getCategories().size());
        assertEquals(Set.of(category1), product.getCategories());
    }

    @Test
    void save_WithMultipleCategories_ShouldThrowValidationException() {
        ProductCreateDto dto = new ProductCreateDto();
        dto.setName("Дрель PRO");
        dto.setPrice(new BigDecimal("15000.00"));
        dto.setCategoryIds(List.of(1L, 2L));

        Product product = Product.builder()
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .categories(new HashSet<>())
                .build();
        when(productMapperService.toEntity(dto)).thenReturn(product);

        ValidationException exception = assertThrows(ValidationException.class,
                () -> productService.save(dto));

        assertEquals("Товар может быть только в одной категории", exception.getMessage());
        verify(categoryRepository, never()).findById(any());
        verify(productRepository, never()).save(any());
    }

    @Test
    void update_ShouldUpdateProductAndCategory() {
        // Arrange
        Long productId = 1L;
        ProductUpdateDto dto = new ProductUpdateDto();
        dto.setName("Дрель PRO Updated");
        dto.setPrice(new BigDecimal("16000.00"));
        dto.setCategoryIds(List.of(1L));

        Product existingProduct = Product.builder()
                .id(productId)
                .name("Дрель PRO")
                .price(new BigDecimal("15000.00"))
                .categories(new HashSet<>())
                .build();

        Category category1 = Category.builder().id(1L).name("Электроинструменты").build();

        Product updatedProduct = Product.builder()
                .id(productId)
                .name("Дрель PRO Updated")
                .price(new BigDecimal("16000.00"))
                .categories(Set.of(category1))
                .build();

        ProductDto expectedDto = new ProductDto();

        when(productRepository.findById(productId)).thenReturn(Optional.of(existingProduct));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category1));
        when(productRepository.save(existingProduct)).thenReturn(updatedProduct);
        when(productMapperService.toDto(updatedProduct)).thenReturn(expectedDto);

        // Act
        ProductDto result = productService.update(productId, dto);

        // Assert
        assertNotNull(result);
        verify(productMapperService).updateEntityFromDto(dto, existingProduct);
        verify(productRepository).save(existingProduct);
        assertEquals(Set.of(category1), existingProduct.getCategories());
    }

    @Test
    void search_ShouldIncludeCategoryIdsInAdminDto() {
        Category category1 = Category.builder().id(1L).name("Электроинструменты").build();
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .title("drill-pro")
                .sku("SKU-1")
                .price(new BigDecimal("15000.00"))
                .active(true)
                .categories(Set.of(category1))
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        when(productRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(product)));

        Page<ProductAdminDto> result = productService.search(
                null, null, null, null, null, null, null, PageRequest.of(0, 10));

        assertEquals(1, result.getContent().size());
        assertEquals(List.of(1L), result.getContent().get(0).getCategoryIds());
    }

    @Test
    void updateCategories_ShouldSaveSingleCategory() {
        Category category1 = Category.builder().id(1L).name("Электроинструменты").build();
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .categories(new HashSet<>(Set.of(category1)))
                .build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(categoryRepository.findAllById(List.of(1L))).thenReturn(List.of(category1));

        List<Long> result = productService.updateCategories(1L, List.of(1L, 1L), 5L);

        assertEquals(List.of(1L), result);
        assertEquals(Set.of(category1), product.getCategories());
        assertEquals(5L, product.getUpdatedByUserId());
        verify(productRepository).saveAndFlush(product);
    }

    @Test
    void updateCategories_WithMultipleCategories_ShouldThrowValidationException() {
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .categories(new HashSet<>())
                .build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));

        ValidationException exception = assertThrows(ValidationException.class,
                () -> productService.updateCategories(1L, List.of(1L, 2L), 5L));

        assertEquals("Товар может быть только в одной категории", exception.getMessage());
        verify(categoryRepository, never()).findAllById(any());
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void updateCategories_WithEmptyList_ShouldClearCategories() {
        Category category1 = Category.builder().id(1L).name("Электроинструменты").build();
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .categories(new HashSet<>(Set.of(category1)))
                .build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));

        List<Long> result = productService.updateCategories(1L, List.of(), 5L);

        assertTrue(result.isEmpty());
        assertTrue(product.getCategories().isEmpty());
        verify(categoryRepository, never()).findAllById(any());
        verify(productRepository).saveAndFlush(product);
    }

    @Test
    void updateCategories_WithUnknownCategory_ShouldThrowValidationException() {
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .categories(new HashSet<>())
                .build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));
        when(categoryRepository.findAllById(List.of(99L))).thenReturn(List.of());

        ValidationException exception = assertThrows(ValidationException.class,
                () -> productService.updateCategories(1L, List.of(99L), 5L));

        assertEquals("Категория не найдена: [99]", exception.getMessage());
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void findCategoryIds_ShouldReturnSingleId() {
        Category category1 = Category.builder().id(1L).name("Электроинструменты").build();
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .categories(Set.of(category1))
                .build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));

        assertEquals(List.of(1L), productService.findCategoryIds(1L));
    }

    @Test
    void updateProductType_ShouldSaveTypeAndAuditFields() {
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .productType(ProductType.OTHER)
                .build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));

        ProductType result = productService.updateProductType(1L, ProductType.TOOL, 5L);

        assertEquals(ProductType.TOOL, result);
        assertEquals(ProductType.TOOL, product.getProductType());
        assertEquals(5L, product.getUpdatedByUserId());
        assertNotNull(product.getUpdatedAt());
        verify(productRepository).saveAndFlush(product);
    }

    @Test
    void updateProductType_WithNull_ShouldThrowValidationException() {
        ValidationException exception = assertThrows(ValidationException.class,
                () -> productService.updateProductType(1L, null, 5L));

        assertEquals("Тип товара обязателен", exception.getMessage());
        verify(productRepository, never()).findById(any());
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void updateProductType_WithUnknownProduct_ShouldThrowNotFound() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> productService.updateProductType(99L, ProductType.TOOL, 5L));

        assertEquals(404, exception.getStatusCode().value());
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void findProductType_ShouldReturnCurrentType() {
        Product product = Product.builder().id(1L).name("Дрель PRO").productType(ProductType.ZUBR).build();
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));

        assertEquals(ProductType.ZUBR, productService.findProductType(1L));
    }

    @Test
    void search_WithNullProductType_ShouldShowDashInsteadOfNpe() {
        Product product = Product.builder()
                .id(1L)
                .name("Дрель PRO")
                .productType(null)
                .categories(Set.of())
                .build();
        when(productRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(product)));

        Page<ProductAdminDto> result = productService.search(
                null, null, null, null, null, null, null, PageRequest.of(0, 10));

        assertEquals(1, result.getContent().size());
        assertEquals("—", result.getContent().get(0).getProductType());
    }
}
