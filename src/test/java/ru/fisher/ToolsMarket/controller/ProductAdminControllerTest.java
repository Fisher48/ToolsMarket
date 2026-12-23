package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductAdminDto;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.models.*;
import ru.fisher.ToolsMarket.service.AttributeRemapService;
import ru.fisher.ToolsMarket.service.AttributeService;
import ru.fisher.ToolsMarket.service.CategoryService;
import ru.fisher.ToolsMarket.service.ImageStorageService;
import ru.fisher.ToolsMarket.service.ProductService;
import ru.fisher.ToolsMarket.service.UserService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class ProductAdminControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private ProductService productService;
    @MockitoBean
    private CategoryService categoryService;
    @MockitoBean
    private ImageStorageService imageStorageService;
    @MockitoBean
    private AttributeService attributeService;
    @MockitoBean
    private AttributeRemapService attributeRemapService;
    @MockitoBean
    private UserService userService;

    private void stubAdminUser() {
        when(userService.findByUsername("testuser"))
                .thenReturn(Optional.of(User.builder().id(1L).username("testuser").build()));
    }

    private Product createTestProductWithDetails() {
        Category category = Category.builder()
                .id(1L)
                .name("Электроинструменты")
                .attributes(new HashSet<>())
                .build();

        Attribute attribute = Attribute.builder()
                .id(1L)
                .name("Мощность")
                .category(category)
                .build();

        category.setAttributes(Set.of(attribute));

        ProductAttributeValue attributeValue = ProductAttributeValue.builder()
                .id(1L)
                .attribute(attribute)
                .value("850")
                .build();

        return Product.builder()
                .id(1L)
                .name("Test Product")
                .title("test-product")
                .sku("TEST001")
                .price(new BigDecimal("999.99"))
                .currency("RUB")
                .shortDescription("Short description")
                .description("Full description")
                .active(true)
                .attributeValues(Set.of(attributeValue))
                .categories(new HashSet<>())
                .images(new HashSet<>())
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    private ProductImage createTestProductImage() {
        return ProductImage.builder()
                .id(1L)
                .url("http://localhost:8080/images/test_product_123.jpg")
                .alt("Test Image")
                .sortOrder(0)
                .build();
    }

    private Category createTestCategory() {
        return Category.builder()
                .id(1L)
                .name("Test Category")
                .title("test-category")
                .build();
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void index_ShouldReturnProductsPage() throws Exception {
        // Given
        ProductAdminDto dto = new ProductAdminDto(1L, "Test Product", "test-product",
                "TEST001", new BigDecimal("999.99"), true, ProductAvailability.IN_STOCK, ProductType.OTHER,
                List.of(), List.of(), Instant.now(), null, null, null, null);
        Page<ProductAdminDto> page = new PageImpl<>(List.of(dto));

        when(productService.search(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(page);
        when(categoryService.findAllCategories()).thenReturn(List.of());

        // When & Then
        mockMvc.perform(get("/admin/products").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/products/index"))
                .andExpect(model().attributeExists("productPage", "categories", "currentSort"))
                .andExpect(model().attribute("productPage", page));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void show_WhenProductExists_ShouldReturnProductView() throws Exception {
        // Given
        Product product = createTestProductWithDetails();
        Map<Attribute, String> mockAttributes = Map.of();

        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(product));
        when(attributeService.getProductAttributes(product)).thenReturn(mockAttributes);

        // When & Then
        mockMvc.perform(get("/admin/products/1").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/products/show"))
                .andExpect(model().attributeExists("product", "productAttributes"))
                .andExpect(model().attribute("product", product))
                .andExpect(model().attribute("productAttributes", mockAttributes));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void show_WhenProductNotExists_ShouldReturnNotFound() throws Exception {
        // Given
        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.empty());

        // When & Then
        mockMvc.perform(get("/admin/products/1").with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void newProduct_ShouldReturnNewProductForm() throws Exception {
        // Given
        when(categoryService.findAllCategories()).thenReturn(List.of(createTestCategory()));

        // When & Then
        mockMvc.perform(get("/admin/products/new").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/products/new"))
                .andExpect(model().attributeExists("product", "categories", "parsedImageUrls"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WithImage_ShouldSaveProductWithImage() throws Exception {
        // Given
        stubAdminUser();
        Product product = createTestProductWithDetails();
        ProductImage productImage = createTestProductImage();

        when(productService.saveEntity(any(Product.class))).thenReturn(product);
        when(imageStorageService.isImage(any())).thenReturn(true);
        when(imageStorageService.saveImage(any(), anyString())).thenReturn(productImage);

        MockMultipartFile imageFile = new MockMultipartFile(
                "images", "test.jpg", "image/jpeg", "test image content".getBytes()
        );

        // When & Then
        mockMvc.perform(multipart("/admin/products")
                        .file(imageFile)
                        .param("name", "Test Product")
                        .param("title", "test-product")
                        .param("price", "999.99")
                        .param("currency", "RUB")
                        .param("active", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        verify(productService, times(2)).saveEntity(any(Product.class));
        verify(imageStorageService, times(1)).saveImage(any(), anyString());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WithMultipleImages_ShouldSaveAllImages() throws Exception {
        // Given
        stubAdminUser();
        Product product = createTestProductWithDetails();
        ProductImage image1 = ProductImage.builder().id(1L).url("url1").alt("alt1").build();
        ProductImage image2 = ProductImage.builder().id(2L).url("url2").alt("alt2").build();

        when(productService.saveEntity(any(Product.class))).thenReturn(product);
        when(imageStorageService.isImage(any())).thenReturn(true);
        when(imageStorageService.saveImage(any(), anyString()))
                .thenReturn(image1)
                .thenReturn(image2);

        MockMultipartFile imageFile1 = new MockMultipartFile(
                "images", "test1.jpg", "image/jpeg", "content1".getBytes()
        );
        MockMultipartFile imageFile2 = new MockMultipartFile(
                "images", "test2.jpg", "image/jpeg", "content2".getBytes()
        );

        // When & Then
        mockMvc.perform(multipart("/admin/products")
                        .file(imageFile1)
                        .file(imageFile2)
                        .param("name", "Test Product")
                        .param("title", "test-product")
                        .param("price", "999.99")
                        .param("currency", "RUB")
                        .param("active", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        verify(imageStorageService, times(2)).saveImage(any(), anyString());
        verify(imageStorageService, times(2)).isImage(any());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WithInvalidImage_ShouldSkipInvalidFile() throws Exception {
        // Given
        stubAdminUser();
        Product product = createTestProductWithDetails();

        when(productService.saveEntity(any(Product.class))).thenReturn(product);
        when(imageStorageService.isImage(any())).thenReturn(false);

        MockMultipartFile invalidFile = new MockMultipartFile(
                "images", "test.txt", "text/plain", "text content".getBytes()
        );

        // When & Then
        mockMvc.perform(multipart("/admin/products")
                        .file(invalidFile)
                        .param("name", "Test Product")
                        .param("title", "test-product")
                        .param("price", "999.99")
                        .param("currency", "RUB")
                        .param("active", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        verify(imageStorageService, never()).saveImage(any(), anyString());
        verify(imageStorageService, times(1)).isImage(any());
        verify(productService, times(2)).saveEntity(any(Product.class));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WithEmptyImage_ShouldSkipEmptyFile() throws Exception {
        // Given
        stubAdminUser();
        Product product = createTestProductWithDetails();

        when(productService.saveEntity(any(Product.class))).thenReturn(product);

        MockMultipartFile emptyFile = new MockMultipartFile(
                "images", "empty.jpg", "image/jpeg", new byte[0]
        );

        // When & Then
        mockMvc.perform(multipart("/admin/products")
                        .file(emptyFile)
                        .param("name", "Test Product")
                        .param("title", "test-product")
                        .param("price", "999.99")
                        .param("currency", "RUB")
                        .param("active", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        verify(imageStorageService, never()).saveImage(any(), anyString());
        verify(imageStorageService, never()).isImage(any());
        verify(productService, times(2)).saveEntity(any(Product.class));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_ShouldSaveProductAndRedirect() throws Exception {
        // Given
        stubAdminUser();
        Product product = createTestProductWithDetails();
        when(productService.saveEntity(any(Product.class))).thenReturn(product);
        when(productService.normalizeCategoryIds(List.of(1L))).thenReturn(List.of(1L));
        when(categoryService.findByIds(List.of(1L))).thenReturn(List.of(createTestCategory()));

        // When & Then
        mockMvc.perform(post("/admin/products").with(csrf())
                        .param("name", "New Product")
                        .param("title", "new-product")
                        .param("sku", "NEW001")
                        .param("price", "1000.00")
                        .param("currency", "RUB")
                        .param("shortDescription", "Short desc")
                        .param("description", "Full desc")
                        .param("active", "true")
                        .param("categoryIds", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        verify(categoryService).findByIds(List.of(1L));
        verify(productService, times(2)).saveEntity(any(Product.class));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WithoutActiveParam_ShouldCreateActiveProduct() throws Exception {
        stubAdminUser();
        when(productService.saveEntity(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/admin/products").with(csrf())
                        .param("name", "New Product")
                        .param("title", "new-product-active")
                        .param("sku", "NEW002")
                        .param("price", "1000.00")
                        .param("currency", "RUB"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productService, times(2)).saveEntity(captor.capture());
        assertTrue(captor.getAllValues().get(0).isActive());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WithActiveFalse_ShouldCreateInactiveProduct() throws Exception {
        stubAdminUser();
        when(productService.saveEntity(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/admin/products").with(csrf())
                        .param("name", "New Product")
                        .param("title", "new-product-inactive")
                        .param("sku", "NEW003")
                        .param("price", "1000.00")
                        .param("currency", "RUB")
                        .param("active", "false"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productService, times(2)).saveEntity(captor.capture());
        assertFalse(captor.getAllValues().get(0).isActive());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WithMultipleCategories_ShouldRedirectWithError() throws Exception {
        stubAdminUser();
        when(productService.normalizeCategoryIds(List.of(1L, 2L)))
                .thenThrow(new ValidationException("Товар может быть только в одной категории"));

        mockMvc.perform(post("/admin/products").with(csrf())
                        .param("name", "New Product")
                        .param("title", "new-product")
                        .param("price", "1000.00")
                        .param("currency", "RUB")
                        .param("active", "true")
                        .param("categoryIds", "1", "2"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/new"))
                .andExpect(flash().attribute("error", "Товар может быть только в одной категории"));

        verify(productService, never()).saveEntity(any(Product.class));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void edit_WhenProductExists_ShouldReturnEditForm() throws Exception {
        // Given
        Product product = createTestProductWithDetails();
        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(product));
        when(categoryService.findAllCategories()).thenReturn(List.of(createTestCategory()));

        // When & Then
        mockMvc.perform(get("/admin/products/1/edit").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/products/edit"))
                .andExpect(model().attributeExists("product", "categories"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void editProductForm_ShouldLoadAttributesAndValues() throws Exception {
        // Arrange
        Long productId = 1L;

        Category category = Category.builder()
                .id(1L)
                .name("Электроинструменты")
                .attributes(new HashSet<>())
                .build();

        Attribute attribute = Attribute.builder()
                .id(1L)
                .name("Мощность")
                .category(category)
                .build();

        ProductAttributeValue attributeValue = ProductAttributeValue.builder()
                .attribute(attribute)
                .value("850")
                .build();

        Product product = Product.builder()
                .id(productId)
                .name("Дрель PRO")
                .categories(new HashSet<>())
                .attributeValues(Set.of(attributeValue))
                .build();

        when(productService.findByIdWithAllRelations(productId)).thenReturn(Optional.of(product));
        when(categoryService.findAllCategories()).thenReturn(List.of(category));

        // Act & Assert
        mockMvc.perform(get("/admin/products/{id}/edit", productId).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/products/edit"))
                .andExpect(model().attributeExists("product", "currentValues"))
                .andExpect(model().attribute("currentValues", hasKey(1L)))
                .andExpect(model().attribute("currentValues", hasEntry(1L, "850")));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateInfo_ShouldUpdateProductAndRedirect() throws Exception {
        // Given
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));
        when(productService.normalizeCategoryIds(List.of(1L))).thenReturn(List.of(1L));
        when(categoryService.findByIds(List.of(1L))).thenReturn(List.of(createTestCategory()));

        // When & Then
        mockMvc.perform(post("/admin/products/1/update-info").with(csrf())
                        .param("name", "Updated Product")
                        .param("title", "updated-product")
                        .param("sku", "UPD001")
                        .param("price", "1500.00")
                        .param("currency", "RUB")
                        .param("shortDescription", "Updated short desc")
                        .param("description", "Updated full desc")
                        .param("active", "true", "false")
                        .param("categoryIds", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#main-info"))
                .andExpect(flash().attributeExists("message"));

        assertTrue(existingProduct.isActive());
        verify(productService, times(1)).saveEntity(any(Product.class));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateInfo_WithAvailability_ShouldUpdateStatus() throws Exception {
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));

        mockMvc.perform(post("/admin/products/1/update-info").with(csrf())
                        .param("name", "Updated Product")
                        .param("title", "updated-product")
                        .param("price", "1500.00")
                        .param("currency", "RUB")
                        .param("active", "true")
                        .param("availability", "ON_ORDER"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#main-info"))
                .andExpect(flash().attributeExists("message"));

        assertEquals(ProductAvailability.ON_ORDER, existingProduct.getAvailability());
        verify(productService).saveEntity(existingProduct);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateInfo_WithoutActiveParam_ShouldDeactivateProduct() throws Exception {
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));

        mockMvc.perform(post("/admin/products/1/update-info").with(csrf())
                        .param("name", "Updated Product")
                        .param("title", "updated-product")
                        .param("price", "1500.00")
                        .param("currency", "RUB"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#main-info"))
                .andExpect(flash().attributeExists("message"));

        assertFalse(existingProduct.isActive());
        verify(productService).saveEntity(existingProduct);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateInfo_WithMultipleCategories_ShouldNotSaveProduct() throws Exception {
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));
        when(productService.normalizeCategoryIds(List.of(1L, 2L)))
                .thenThrow(new ValidationException("Товар может быть только в одной категории"));

        mockMvc.perform(post("/admin/products/1/update-info").with(csrf())
                        .param("name", "Updated Product")
                        .param("title", "updated-product")
                        .param("price", "1500.00")
                        .param("currency", "RUB")
                        .param("active", "true")
                        .param("categoryIds", "1", "2"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#main-info"))
                .andExpect(flash().attribute("error", "Ошибка: Товар может быть только в одной категории"));

        verify(productService, never()).saveEntity(any());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateInfo_WithoutCategoryIds_ShouldClearCategoriesWithoutFindByIds() throws Exception {
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        existingProduct.getCategories().add(Category.builder().id(1L).name("Старая категория").build());
        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));

        mockMvc.perform(post("/admin/products/1/update-info").with(csrf())
                        .param("name", "Updated Product")
                        .param("title", "updated-product")
                        .param("price", "1500.00")
                        .param("currency", "RUB")
                        .param("active", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#main-info"));

        verify(categoryService, never()).findByIds(any());
        assertTrue(existingProduct.getCategories().isEmpty());
        verify(productService).saveEntity(existingProduct);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateImages_WithNewImage_ShouldAddImageToProduct() throws Exception {
        // Given
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        ProductImage newImage = createTestProductImage();

        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));
        when(imageStorageService.isImage(any())).thenReturn(true);
        when(imageStorageService.saveImage(any(), anyString())).thenReturn(newImage);

        MockMultipartFile newImageFile = new MockMultipartFile(
                "newImages", "new-image.jpg", "image/jpeg", "new image content".getBytes()
        );

        // When & Then
        mockMvc.perform(multipart("/admin/products/1/update-images")
                        .file(newImageFile)
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#images"))
                .andExpect(flash().attributeExists("message"));

        verify(imageStorageService, times(1)).saveImage(any(), anyString());
        verify(productService, times(1)).saveEntity(existingProduct);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateImages_WithDeleteImageIds_ShouldRemoveImages() throws Exception {
        // Given
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        ProductImage imageToDelete = createTestProductImage();
        existingProduct.getImages().add(imageToDelete);

        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));
        doNothing().when(imageStorageService).deleteImage(anyString());

        // When & Then
        mockMvc.perform(multipart("/admin/products/1/update-images")
                        .with(csrf())
                        .param("deleteImageIds", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#images"));

        verify(imageStorageService, times(1))
                .deleteImage("http://localhost:8080/images/test_product_123.jpg");
        verify(productService, times(1)).saveEntity(existingProduct);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateImages_WithNewImageAndDeleteExisting_ShouldHandleBoth() throws Exception {
        // Given
        stubAdminUser();
        Product existingProduct = createTestProductWithDetails();
        ProductImage existingImage = createTestProductImage();
        ProductImage newImage = ProductImage.builder().id(2L).url("new-url").alt("new").build();

        existingProduct.getImages().add(existingImage);

        when(productService.findByIdWithAllRelations(1L)).thenReturn(Optional.of(existingProduct));
        when(imageStorageService.isImage(any())).thenReturn(true);
        when(imageStorageService.saveImage(any(), anyString())).thenReturn(newImage);
        doNothing().when(imageStorageService).deleteImage(anyString());

        MockMultipartFile newImageFile = new MockMultipartFile(
                "newImages", "new.jpg", "image/jpeg", "content".getBytes()
        );

        // When & Then
        mockMvc.perform(multipart("/admin/products/1/update-images")
                        .file(newImageFile)
                        .with(csrf())
                        .param("deleteImageIds", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1#images"));

        verify(imageStorageService, times(1))
                .deleteImage("http://localhost:8080/images/test_product_123.jpg");
        verify(imageStorageService, times(1)).saveImage(any(), anyString());
        verify(productService, times(1)).saveEntity(existingProduct);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void delete_ShouldDeleteProductAndRedirect() throws Exception {
        // Given
        doNothing().when(productService).deleteEntity(1L);

        // When & Then
        mockMvc.perform(post("/admin/products/1/delete").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        verify(productService, times(1)).deleteEntity(1L);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void specificationsForm_ShouldReturnSpecificationsView() throws Exception {
        // Arrange
        Long productId = 1L;

        Category category = Category.builder()
                .id(1L)
                .name("Электроинструменты")
                .attributes(new HashSet<>())
                .build();

        Product product = Product.builder()
                .id(productId)
                .name("Дрель PRO")
                .categories(Set.of(category))
                .attributeValues(new LinkedHashSet<>())
                .build();

        when(productService.findWithDetailsById(productId)).thenReturn(Optional.of(product));

        // Act & Assert
        mockMvc.perform(get("/admin/products/{id}/specifications", productId).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/products/specifications"))
                .andExpect(model().attributeExists("product", "attributes", "currentValues"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void saveSpecifications_WithValidData_ShouldSaveAndRedirect() throws Exception {
        // Arrange
        stubAdminUser();
        Long productId = 1L;
        Product product = Product.builder().id(productId).name("Дрель PRO").build();

        when(productService.findWithDetailsById(productId)).thenReturn(Optional.of(product));

        // Act & Assert
        mockMvc.perform(post("/admin/products/{id}/specifications", productId)
                        .with(csrf())
                        .param("attr_1", "850")
                        .param("attr_2", "Черный")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/" + productId));

        verify(attributeService).saveProductAttributes(eq(product), any(Map.class));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void remapSpecifications_ShouldRemapAndRedirectWithMessage() throws Exception {
        stubAdminUser();
        when(attributeRemapService.remap(1L, 1L)).thenReturn(new AttributeRemapService.Result(3, 1, 2));

        mockMvc.perform(post("/admin/products/{id}/specifications/remap", 1L).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products/1"))
                .andExpect(flash().attribute("successMessage",
                        "Характеристики перенесены: 3. Не перенесено из-за уже заполненных значений: 1"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void remapSpecifications_NothingToMove_ShouldSayNothingToDo() throws Exception {
        stubAdminUser();
        when(attributeRemapService.remap(1L, 1L)).thenReturn(new AttributeRemapService.Result(0, 0, 0));

        mockMvc.perform(post("/admin/products/{id}/specifications/remap", 1L).with(csrf()))
                .andExpect(redirectedUrl("/admin/products/1"))
                .andExpect(flash().attribute("successMessage", "Переносить нечего"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void getCategories_ShouldReturnSingleCategoryIdJson() throws Exception {
        when(productService.findCategoryIds(1L)).thenReturn(List.of(1L));

        mockMvc.perform(get("/admin/products/1/categories")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryIds.length()").value(1))
                .andExpect(jsonPath("$.categoryIds[0]").value(1));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateCategories_ShouldSaveCategoryAndReturnForeignCount() throws Exception {
        stubAdminUser();
        when(productService.updateCategories(1L, List.of(1L), 1L))
                .thenReturn(List.of(1L));
        when(attributeRemapService.countForeignValues(1L)).thenReturn(3L);

        mockMvc.perform(post("/admin/products/1/categories")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryIds\":[1]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryIds.length()").value(1))
                .andExpect(jsonPath("$.categoryIds[0]").value(1))
                .andExpect(jsonPath("$.foreignCount").value(3));

        verify(productService).updateCategories(1L, List.of(1L), 1L);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateCategories_WithMultipleCategories_ShouldReturnBadRequestJson() throws Exception {
        stubAdminUser();
        when(productService.updateCategories(1L, List.of(1L, 2L), 1L))
                .thenThrow(new ValidationException("Товар может быть только в одной категории"));

        mockMvc.perform(post("/admin/products/1/categories")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryIds\":[1,2]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Товар может быть только в одной категории"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateCategories_WithEmptyList_ShouldClearCategories() throws Exception {
        stubAdminUser();
        when(productService.updateCategories(1L, List.of(), 1L)).thenReturn(List.of());
        when(attributeRemapService.countForeignValues(1L)).thenReturn(0L);

        mockMvc.perform(post("/admin/products/1/categories")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryIds\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryIds").isEmpty())
                .andExpect(jsonPath("$.foreignCount").value(0));

        verify(productService).updateCategories(1L, List.of(), 1L);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateCategories_WithMissingCategoryIds_ShouldReturnBadRequestJson() throws Exception {
        stubAdminUser();

        mockMvc.perform(post("/admin/products/1/categories")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Поле categoryIds обязательно"));

        verify(productService, never()).updateCategories(any(), any(), any());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateCategories_WithUnknownCategory_ShouldReturnBadRequestJson() throws Exception {
        stubAdminUser();
        when(productService.updateCategories(1L, List.of(99L), 1L))
                .thenThrow(new ru.fisher.ToolsMarket.exceptions.ValidationException(
                        "Категория не найдена: [99]"));

        mockMvc.perform(post("/admin/products/1/categories")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryIds\":[99]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Категория не найдена: [99]"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateCategories_WithMalformedJson_ShouldReturnBadRequestJson() throws Exception {
        mockMvc.perform(post("/admin/products/1/categories")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Некорректное тело запроса"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void remapCategories_ShouldReturnMovedAndRemainingForeign() throws Exception {
        stubAdminUser();
        when(attributeRemapService.remap(1L, 1L))
                .thenReturn(new AttributeRemapService.Result(3, 1, 1));
        when(attributeRemapService.countForeignValues(1L)).thenReturn(0L);

        mockMvc.perform(post("/admin/products/1/categories/remap")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moved").value(3))
                .andExpect(jsonPath("$.remainingForeign").value(0));

        verify(attributeRemapService).remap(1L, 1L);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void getProductType_ShouldReturnCurrentType() throws Exception {
        when(productService.findProductType(1L)).thenReturn(ProductType.TOOL);

        mockMvc.perform(get("/admin/products/1/product-type")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productType").value("TOOL"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void getProductType_WhenEmpty_ShouldReturnNull() throws Exception {
        when(productService.findProductType(1L)).thenReturn(null);

        mockMvc.perform(get("/admin/products/1/product-type")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productType").doesNotExist());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateProductType_ShouldSaveAndReturnType() throws Exception {
        stubAdminUser();
        when(productService.updateProductType(1L, ProductType.TOOL, 1L)).thenReturn(ProductType.TOOL);

        mockMvc.perform(post("/admin/products/1/product-type")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productType\":\"TOOL\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productType").value("TOOL"));

        verify(productService).updateProductType(1L, ProductType.TOOL, 1L);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateProductType_WithEmptyValue_ShouldReturnBadRequestJson() throws Exception {
        stubAdminUser();

        mockMvc.perform(post("/admin/products/1/product-type")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productType\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Тип товара обязателен"));

        verify(productService, never()).updateProductType(any(), any(), any());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateProductType_WithUnknownValue_ShouldReturnBadRequestJson() throws Exception {
        stubAdminUser();

        mockMvc.perform(post("/admin/products/1/product-type")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productType\":\"NOPE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Неизвестный тип товара: NOPE"));

        verify(productService, never()).updateProductType(any(), any(), any());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void updateProductType_WhenServiceRejects_ShouldReturnBadRequestJson() throws Exception {
        stubAdminUser();
        when(productService.updateProductType(1L, ProductType.TOOL, 1L))
                .thenThrow(new ValidationException("Тип товара обязателен"));

        mockMvc.perform(post("/admin/products/1/product-type")
                        .with(csrf())
                        .accept(MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productType\":\"TOOL\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Тип товара обязателен"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void index_ShouldPreselectCurrentProductType() throws Exception {
        ProductAdminDto dto = new ProductAdminDto(1L, "Test Product", "test-product",
                "TEST001", new BigDecimal("999.99"), true, ProductAvailability.IN_STOCK, ProductType.TOOL,
                List.of(), List.of(), Instant.now(), null, null, null, null);
        when(productService.search(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(dto)));
        when(categoryService.findAllCategories()).thenReturn(List.of());

        String html = mockMvc.perform(get("/admin/products").with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        org.jsoup.nodes.Document doc = org.jsoup.Jsoup.parse(html);
        assertEquals(ProductType.TOOL.getDisplayName(),
                doc.selectFirst(".product-type-trigger .product-type-label").text());
        assertEquals("TOOL",
                doc.selectFirst(".product-type-option.active").attr("data-product-type-code"));
        assertEquals(ProductType.values().length, doc.select(".product-type-option").size());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void index_WithoutProductType_ShouldShowDisabledPlaceholder() throws Exception {
        ProductAdminDto dto = new ProductAdminDto(1L, "Test Product", "test-product",
                "TEST001", new BigDecimal("999.99"), true, ProductAvailability.IN_STOCK, null,
                List.of(), List.of(), Instant.now(), null, null, null, null);
        when(productService.search(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(dto)));
        when(categoryService.findAllCategories()).thenReturn(List.of());

        String html = mockMvc.perform(get("/admin/products").with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        org.jsoup.nodes.Document doc = org.jsoup.Jsoup.parse(html);
        assertEquals("— не указан —",
                doc.selectFirst(".product-type-trigger .product-type-label").text());
        assertTrue(doc.select(".product-type-option.active").isEmpty());
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void index_ShouldRenderCompactTableWithMergedStatusAndAuthor() throws Exception {
        ProductAdminDto dto = new ProductAdminDto(7L, "Перфоратор SDS-Plus", "perforator-sds-plus",
                "PERF001", new BigDecimal("12999.00"), true, ProductAvailability.IN_STOCK, ProductType.TOOL,
                List.of("Перфораторы"), List.of(1L), Instant.parse("2026-01-15T10:00:00Z"),
                null, "Иван", null, "Пётр");
        when(productService.search(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(dto)));
        when(categoryService.findAllCategories()).thenReturn(List.of());

        String html = mockMvc.perform(get("/admin/products").with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        org.jsoup.nodes.Document doc = org.jsoup.Jsoup.parse(html);
        assertEquals(9, doc.select(".products-table thead th").size());
        assertEquals("Перфоратор SDS-Plus",
                doc.selectFirst(".product-name").text());
        assertEquals("Перфоратор SDS-Plus",
                doc.selectFirst(".product-name").attr("title"));
        assertEquals("perforator-sds-plus",
                doc.selectFirst(".product-slug").attr("title"));
        assertEquals("Перфораторы — изменить категорию",
                doc.selectFirst(".category-badge").attr("title"));
        assertEquals(2, doc.select(".status-cell .badge").size());
        String authorText = doc.selectFirst(".author-cell").text();
        assertTrue(authorText.contains("Иван"));
        assertTrue(authorText.contains("Пётр"));
    }
}
