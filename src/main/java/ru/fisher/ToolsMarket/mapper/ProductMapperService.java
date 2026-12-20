package ru.fisher.ToolsMarket.mapper;

import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import ru.fisher.ToolsMarket.dto.CategoryDTO.CategorySimpleDto;
import ru.fisher.ToolsMarket.dto.ProductDTO.*;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.models.ProductImage;
import ru.fisher.ToolsMarket.models.ProductType;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.service.CurrentUserService;
import ru.fisher.ToolsMarket.service.DiscountService;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductMapperService {

    private final ModelMapper modelMapper;
    private final DiscountService discountService;
    private final CurrentUserService currentUserService;

    /**
     * Конвертация Product в ProductDto с учетом скидок текущего пользователя
     */
    public ProductDto toDto(Product product) {
        return toDto(product, getCurrentUser());
    }

    /**
     * Конвертация с указанием пользователя для расчета скидок
     */
    public ProductDto toDto(Product product, User user) {
        ProductDto dto = ProductDto.builder()
                .id(product.getId())
                .name(product.getName())
                .title(product.getTitle())
                .shortDescription(product.getShortDescription())
                .description(product.getDescription())
                .sku(product.getSku())
                .price(product.getPrice())
                .currency(product.getCurrency())
                .active(product.isActive())
                .availability(product.getAvailability())
                .productType(product.getProductType())
                .createdAt(product.getCreatedAt())
                .updatedAt(product.getUpdatedAt())
                .build();

        // ДОБАВЛЯЕМ ИЗОБРАЖЕНИЯ
        if (product.getImages() != null) {
            List<ProductImageDto> imageDtos = product.getImages().stream()
                    .map(img -> ProductImageDto.builder()
                            .url(img.getUrl())
                            .alt(img.getAlt())
                            .sortOrder(img.getSortOrder())
                            .build())
                    .toList();
            dto.setImages(imageDtos);
        }

        // ДОБАВЛЯЕМ КАТЕГОРИИ
        if (product.getCategories() != null) {
            Set<CategorySimpleDto> categoryDtos = product.getCategories().stream()
                    .map(cat -> CategorySimpleDto.builder()
                            .id(cat.getId())
                            .name(cat.getName())
                            .title(cat.getTitle())
                            .imageUrl(cat.getImageUrl())
                            .build())
                    .collect(Collectors.toSet());
            dto.setCategories(categoryDtos);
        }

        // ДОБАВЛЯЕМ АТРИБУТЫ
        if (product.getAttributeValues() != null) {
            List<ProductAttributeValueDto> attributeDtos = product.getAttributeValues().stream()
                    .map(attrValue -> ProductAttributeValueDto.builder()
                            .id(attrValue.getId())
                            .attributeName(attrValue.getAttribute().getName())
                            .attributeUnit(attrValue.getAttribute().getUnit())
                            .value(attrValue.getValue())
                            .build())
                    .toList();
            dto.setAttributeValues(attributeDtos);
        }

        // Рассчитываем скидку если есть пользователь
        if (user != null && product.getProductType() != null) {
            BigDecimal discountPercentage = discountService.calculateDiscount(user, product);
            if (discountPercentage.compareTo(BigDecimal.ZERO) > 0) {
                dto.setDiscountPercentage(discountPercentage);
                dto.setDiscountedPrice(discountService.getPriceWithDiscount(product, discountPercentage));
                dto.setHasDiscount(true);
            }
        }

        return dto;
    }

    /**
     * Для ProductListDto (списка товаров)
     */
    public ProductListDto toListDto(Product product) {
        return toListDto(product, getCurrentUser());
    }

    public ProductListDto toListDto(Product product, User user) {
        return toListDto(product, user, null);
    }

    /**
     * Список товаров с уже загруженными скидками пользователя: карта нужна, чтобы
     * не делать запрос за скидкой на каждый товар страницы.
     */
    public ProductListDto toListDto(Product product, User user, Map<ProductType, BigDecimal> discounts) {
        ProductListDto dto = ProductListDto.builder()
                .id(product.getId())
                .name(product.getName())
                .title(product.getTitle())
                .shortDescription(product.getShortDescription())
                .sku(product.getSku())
                .price(product.getPrice())
                .currency(product.getCurrency())
                .active(product.isActive())
                .availability(product.getAvailability())
                .productType(product.getProductType())
                .createdAt(product.getCreatedAt())
                .build();

        // Устанавливаем главное изображение
        if (!product.getImages().isEmpty()) {
            ProductImage mainImage = product.getImages().iterator().next();
            dto.setMainImageUrl(mainImage.getUrl());
            dto.setImages(product.getImages().stream()
                    .map(img -> ProductImageDto.builder()
                            .url(img.getUrl())
                            .alt(img.getAlt())
                            .sortOrder(img.getSortOrder())
                            .build())
                    .toList());
        }

        // Рассчитываем скидку если есть пользователь и productType
        if (user != null && product.getProductType() != null) {
            BigDecimal discountPercentage = discounts != null
                    ? discountService.getDiscountPercentage(discounts, product)
                    : discountService.calculateDiscount(user, product);
            if (discountPercentage.compareTo(BigDecimal.ZERO) > 0) {
                dto.setDiscountPercentage(discountPercentage);
                // цену считаем по уже полученному проценту, без повторного запроса
                dto.setDiscountedPrice(discountService.getPriceWithDiscount(product, discountPercentage));
                dto.setHasDiscount(true);
            }
        }

        return dto;
    }

    private User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return currentUserService.findCurrentUser(authentication).orElse(null);
    }

    public Product toEntity(ProductCreateDto dto) {
        return modelMapper.map(dto, Product.class);
    }

    public void updateEntityFromDto(ProductUpdateDto dto, Product product) {
        ProductAvailability previousAvailability = product.getAvailability();
        modelMapper.map(dto, product);
        if (dto.getAvailability() == null) {
            product.setAvailability(previousAvailability != null
                    ? previousAvailability
                    : ProductAvailability.IN_STOCK);
        }
    }
}
