package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import ru.fisher.ToolsMarket.dto.ProductDTO.*;
import ru.fisher.ToolsMarket.exceptions.DuplicateSkuException;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.mapper.ProductMapperService;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.models.ProductType;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.util.PathSegmentEncoder;
import ru.fisher.ToolsMarket.util.SearchQueryBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductService {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final ProductMapperService productMapperService;
    private final AttributeService attributeService;
    private final UserService userService;
    private final DiscountService discountService;
    private final PathSegmentEncoder pathSegmentEncoder;

    @Transactional(readOnly = true)
    public List<Product> findAllEntities() {
        return productRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<Product> findAllWithCategories() {
        return productRepository.findAllWithCategories();
    }

    @Transactional(readOnly = true)
    public Optional<Product> findByIdWithAllRelations(Long id) {
        return productRepository.findByIdWithAllRelations(id);
    }

    public boolean existsBySku(String sku) {
        return productRepository.existsBySku(sku);
    }

    /**
     * Преобразует строку сортировки в объект Sort.
     * Наличие всегда первично: «В наличии» → «Под заказ» → «Нет в наличии»
     * (строковые значения enum лексикографически совпадают с этим порядком),
     * а выбранная сортировка применяется внутри каждой группы наличия.
     */
    public Sort getSort(String sortParam) {
        Sort availabilitySort = Sort.by("availability").ascending();

        if (sortParam == null) {
            return availabilitySort.and(Sort.by("name").ascending());
        }

        Sort selectedSort = switch (sortParam) {
            case "price_asc" -> Sort.by("price").ascending();
            case "price_desc" -> Sort.by("price").descending();
            case "popularity" -> Sort.by("views").descending(); // Популярные — те, у кого больше просмотров
            case "name_desc" -> Sort.by("name").descending();
            default -> Sort.by("name").ascending();
        };

        return availabilitySort.and(selectedSort);
    }

    @Transactional
    public void incrementProductViews(String title) {
        productRepository.findByTitle(title).ifPresent(product -> {
            product.incrementViews();
            productRepository.save(product);
        });
    }

    public Page<ProductAdminDto> search(
            String name,
            String sku,
            Long categoryId,
            Boolean active,
            ProductAvailability availability,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Pageable pageable) {

        long start = System.nanoTime();

        try {
        Specification<Product> spec =
                (root, query, cb) -> cb.conjunction();

        if (name != null && !name.isBlank()) {
            spec = spec.and(ProductSpecification.nameLike(name));
        }

        if (sku != null && !sku.isBlank()) {
            spec = spec.and(ProductSpecification.skuLike(sku));
        }

        if (categoryId != null) {
            spec = spec.and(ProductSpecification.hasCategory(categoryId));
        }

        if (active != null) {
            spec = spec.and(ProductSpecification.hasStatus(active));
        }

        if (availability != null) {
            spec = spec.and(ProductSpecification.hasAvailability(availability));
        }

        if (minPrice != null) {
            spec = spec.and(ProductSpecification.minPrice(minPrice));
        }

        if (maxPrice != null) {
            spec = spec.and(ProductSpecification.maxPrice(maxPrice));
        }

        Page<Product> productPage =
                productRepository.findAll(spec, pageable);

        return productPage.map(this::mapToDto);

        } finally {
            long duration = System.nanoTime() - start;
            log.debug("Загрузка списка товаров заняла: {} мс", duration / 1_000_000);
        }
    }

    private ProductAdminDto mapToDto(Product product) {

        Set<Category> productCategories = product.getCategories() == null ? Set.of() : product.getCategories();
        List<String> categories = productCategories
                .stream()
                .map(Category::getName)
                .toList();
        List<Long> categoryIds = productCategories
                .stream()
                .map(Category::getId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();

        String createdByUserName = null;
        if (product.getCreatedByUserId() != null) {
            createdByUserName = userService.findById(product.getCreatedByUserId())
                    .map(User::getUsername)
                    .orElse(null);
        }

        String updatedByUserName = null;
        if (product.getUpdatedByUserId() != null) {
            updatedByUserName = userService.findById(product.getUpdatedByUserId())
                    .map(User::getUsername)
                    .orElse(null);
        }

        return new ProductAdminDto(
                product.getId(),
                product.getName(),
                product.getTitle(),
                product.getSku(),
                product.getPrice(),
                product.isActive(),
                product.getAvailability(),
                product.getProductType(),
                categories,
                categoryIds,
                product.getCreatedAt(),
                product.getCreatedByUserId(),
                createdByUserName,
                product.getUpdatedByUserId(),
                updatedByUserName
        );
    }

    @Transactional(readOnly = true)
    public List<Long> findCategoryIds(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"));
        Set<Category> categories = product.getCategories() == null ? Set.of() : product.getCategories();
        return categories.stream()
                .map(Category::getId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }

    public List<Long> normalizeCategoryIds(List<Long> categoryIds) {
        if (categoryIds == null) {
            return List.of();
        }
        if (categoryIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new ValidationException("Некорректный идентификатор категории");
        }
        List<Long> uniqueIds = categoryIds.stream().distinct().sorted().toList();
        if (uniqueIds.size() > 1) {
            throw new ValidationException("Товар может быть только в одной категории");
        }
        return uniqueIds;
    }

    @Transactional
    public List<Long> updateCategories(Long productId, List<Long> categoryIds, Long userId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"));
        if (categoryIds == null) {
            throw new ValidationException("Поле categoryIds обязательно");
        }
        List<Long> uniqueIds = normalizeCategoryIds(categoryIds);
        List<Category> categories = uniqueIds.isEmpty()
                ? List.of()
                : categoryRepository.findAllById(uniqueIds);
        Set<Long> foundIds = categories.stream()
                .map(Category::getId)
                .collect(Collectors.toSet());
        List<Long> missingIds = uniqueIds.stream()
                .filter(id -> !foundIds.contains(id))
                .toList();
        if (!missingIds.isEmpty()) {
            throw new ValidationException("Категория не найдена: " + missingIds);
        }

        Set<Category> currentCategories = product.getCategories();
        if (currentCategories == null) {
            product.setCategories(new HashSet<>(categories));
        } else {
            currentCategories.clear();
            currentCategories.addAll(categories);
        }
        product.setUpdatedByUserId(userId);
        product.setUpdatedAt(Instant.now());
        productRepository.saveAndFlush(product);

        return categories.stream()
                .map(Category::getId)
                .sorted()
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductType findProductType(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"));
        return product.getProductType();
    }

    @Transactional
    public ProductType updateProductType(Long productId, ProductType productType, Long userId) {
        if (productType == null) {
            throw new ValidationException("Тип товара обязателен");
        }
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"));
        product.setProductType(productType);
        product.setUpdatedByUserId(userId);
        product.setUpdatedAt(Instant.now());
        productRepository.saveAndFlush(product);
        return productType;
    }

    @Transactional
    public Product saveEntity(Product product) {
        // Проверка на дубликат SKU
        if (product.getSku() != null && !product.getSku().isEmpty()) {
            productRepository.findBySku(product.getSku()).ifPresent(existing -> {
                // Если это новый товар или SKU принадлежит другому товару
                if (product.getId() == null || !existing.getId().equals(product.getId())) {
                    throw new DuplicateSkuException(
                            "Товар с артикулом '" + product.getSku()
                                    + "' уже существует (ID: " + existing.getId() + ")"
                    );
                }
            });
        }
        return productRepository.save(product);
    }

    @Transactional
    public void deleteEntity(Long id) {
        productRepository.deleteById(id);
    }


    public Optional<Product> findEntityById(Long id) {
        return productRepository.findById(id);
    }

    public Optional<ProductDto> findById(Long id) {
        return productRepository.findById(id)
                .map(productMapperService::toDto);
    }

    public Page<ProductListDto> search(String query, Pageable pageable) {
        String tsQuery = SearchQueryBuilder.toTsQuery(query);
        if (tsQuery.isEmpty()) {
            return Page.empty();
        }
        return productRepository.searchProduct(tsQuery, pageable)
                .map(productMapperService::toListDto);
    }

    @Transactional
    public ProductDto save(ProductCreateDto productDto) {
        Product product = productMapperService.toEntity(productDto);

        // Устанавливаем категории вручную
        if (productDto.getCategoryIds() != null) {
            Set<Category> categories = new HashSet<>();
            for (Long categoryId : normalizeCategoryIds(productDto.getCategoryIds())) {
                categoryRepository.findById(categoryId).ifPresent(categories::add);
            }
            product.setCategories(categories);
        }

        Product saved = productRepository.save(product);
        return productMapperService.toDto(saved);
    }

    @Transactional
    public ProductDto update(Long id, ProductUpdateDto productDto) {
        Product existingProduct = productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Product not found"));

        // Обновляем поля через маппер
        productMapperService.updateEntityFromDto(productDto, existingProduct);

        // Обновляем категории если переданы
        if (productDto.getCategoryIds() != null) {
            Set<Category> categories = new HashSet<>();
            for (Long categoryId : normalizeCategoryIds(productDto.getCategoryIds())) {
                categoryRepository.findById(categoryId).ifPresent(categories::add);
            }
            existingProduct.setCategories(categories);
        }

        Product updated = productRepository.save(existingProduct);
        return productMapperService.toDto(updated);
    }

    @Transactional
    public ProductAdminDto updateAvailability(Long id, ProductAvailability availability, Long userId) {
        if (availability == null) {
            throw new ValidationException("Статус наличия обязателен");
        }
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"));
        product.setAvailability(availability);
        product.setUpdatedByUserId(userId);
        product.setUpdatedAt(Instant.now());
        return mapToDto(productRepository.saveAndFlush(product));
    }

    @Transactional
    public void delete(Long id) {
        productRepository.deleteById(id);
    }

    public Product saveWithAttributes(Product product, Map<Long, String> attributeValues) {
        Product savedProduct = productRepository.save(product);
        if (attributeValues != null && !attributeValues.isEmpty()) {
            attributeService.saveProductAttributes(savedProduct, attributeValues);
        }
        return savedProduct;
    }

    // Новый метод для редактирования с полной загрузкой
    public Optional<Product> findWithDetailsById(Long id) {
        return productRepository.findWithDetailsById(id);
    }

    /**
     * Поиск с учетом скидок
     */
    public Page<ProductListDto> searchWithDiscounts(String query, User user, Pageable pageable) {
        String tsQuery = SearchQueryBuilder.toTsQuery(query);
        if (tsQuery.isEmpty()) {
            return Page.empty();
        }

        Page<Product> products = productRepository.searchProduct(tsQuery, pageable);

        // Скидки пользователя — один запрос на страницу вместо запроса на товар
        Map<ProductType, BigDecimal> discounts = discountService.getDiscountsForUser(user);

        return products.map(product -> productMapperService.toListDto(product, user, discounts));
    }

    /**
     * Товары со скидкой для главной страницы.
     * <p>
     * Скидки персональные (по типу пользователя и типу товара), поэтому блок
     * есть только у авторизованных пользователей с активной скидкой.
     * Включает товары всех статусов наличия: скидка — маркетинговая цена,
     * а возможность заказа определяется статусом товара.
     * Список ограничен по размеру: страница главной не должна тянуть весь каталог.
     */
    public List<ProductListDto> getDiscountedProducts(User user, int limit) {
        if (user == null || limit <= 0) {
            return List.of();
        }

        Map<ProductType, BigDecimal> discounts = discountService.getDiscountsForUser(user);
        if (discounts.isEmpty()) {
            return List.of();
        }

        List<Long> ids = productRepository.findActiveIdsByProductTypes(
                discounts.keySet(), PageRequest.of(0, limit));
        if (ids.isEmpty()) {
            return List.of();
        }

        // Порядок id сохраняем: карточки идут от самых популярных
        Map<Long, Product> byId = productRepository.findAllByIdsWithImages(ids).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        List<ProductListDto> result = new ArrayList<>(ids.size());
        for (Long id : ids) {
            Product product = byId.get(id);
            if (product != null) {
                result.add(productMapperService.toListDto(product, user, discounts));
            }
        }
        return result;
    }

    /**
     * Получение товара с учетом скидок
     */
    public Optional<ProductDto> findByTitleWithDiscounts(String title, User user) {
        return productRepository.findByTitleWithAttributes(title)
                .map(product -> productMapperService.toDto(product, user));
    }

    /**
     * Клиент обрезал URL на границе ASCII/не-ASCII и пришёл на /product/&lt;slug&gt;-.
     * Ищем по префиксу и возвращаем канонический title только при единственном
     * совпадении; при нуле или нескольких — null, и контроллер отдаёт обычный 404.
     */
    public String findCanonicalTitleForTruncatedUrl(String title) {
        if (title == null || !title.endsWith("-")) {
            return null;
        }
        List<String> exact = productRepository.findTitlesByPrefix(title).stream()
                .filter(t -> t.startsWith(title))
                .toList();
        return exact.size() == 1 ? exact.get(0) : null;
    }

    public boolean isLegacyProductUrl(String title) {
        return title != null
                && !title.endsWith("-")
                && title.chars().anyMatch(ch -> Character.isDigit(ch) || Character.isUpperCase(ch));
    }

    public String findCanonicalTitleForLegacySkuUrl(String title) {
        if (!isLegacyProductUrl(title)) {
            return null;
        }

        Set<String> candidates = new LinkedHashSet<>();
        int hyphen = title.lastIndexOf('-');
        while (hyphen > 0) {
            candidates.add(title.substring(0, hyphen));
            hyphen = title.lastIndexOf('-', hyphen - 1);
        }
        if (candidates.isEmpty()) {
            return null;
        }

        Set<String> existing = new HashSet<>(productRepository.findTitlesByTitleIn(candidates));
        return candidates.stream()
                .filter(existing::contains)
                .findFirst()
                .orElse(null);
    }

    public List<Object[]> findAllForSitemap() {
        return productRepository.findAllForSitemap();
    }

}
