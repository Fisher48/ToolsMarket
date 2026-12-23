package ru.fisher.ToolsMarket.controller.admin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.fisher.ToolsMarket.dto.ImageOrderDto;
import ru.fisher.ToolsMarket.dto.ParsedProductData;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductAdminDto;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductCategoryUpdateRequest;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductTypeUpdateRequest;
import ru.fisher.ToolsMarket.exceptions.DuplicateSkuException;
import ru.fisher.ToolsMarket.exceptions.ValidationException;
import ru.fisher.ToolsMarket.models.*;
import ru.fisher.ToolsMarket.service.*;
import ru.fisher.ToolsMarket.util.CustomMultipartFile;
import ru.fisher.ToolsMarket.util.SortParser;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@Slf4j
@RequestMapping("/admin/products")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@RequiredArgsConstructor
public class ProductAdminController {

    private final ProductService productService;
    private final CategoryService categoryService;
    private final ImageStorageService imageStorageService;
    private final AttributeService attributeService;
    private final CurrentUserService currentUserService;
    private final ProductParserService parserService;
    private final AttributeRemapService attributeRemapService;

    // Список
    @GetMapping
    public String index(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "id,asc") String sort,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String sku,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) ProductAvailability availability,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            HttpServletRequest request, HttpSession session,
            Model model) {

        Sort sorting = SortParser.parse(sort, Sort.by("id").ascending());

        Pageable pageable = PageRequest.of(page, size, sorting);

        Page<ProductAdminDto> productPage = productService.search(
                name, sku, categoryId, active, availability, minPrice, maxPrice, pageable);

        // Добавляем категории для выпадающего списка
        model.addAttribute("categories", categoryService.findAllCategories());
        model.addAttribute("productPage", productPage);
        model.addAttribute("currentSort", sort);
        model.addAttribute("availabilities", ProductAvailability.values());
        model.addAttribute("allProductTypes", ProductType.values());

        // Сохраняем текущее состояние (URL + параметры) в сессию
        String queryString = request.getQueryString();
        String currentUrl = "/admin/products" +
                (queryString != null && !queryString.isEmpty() ? "?" + queryString : "");
        // Пишем только при изменении URL: иначе каждый просмотр списка товаров
        // порождает delta-запись в SPRING_SESSION_ATTRIBUTES
        if (!currentUrl.equals(session.getAttribute("productAdminListUrl"))) {
            session.setAttribute("productAdminListUrl", currentUrl);
        }

        return "admin/products/index";
    }

    // Просмотр
    @GetMapping("/{id}")
    public String show(@PathVariable Long id, Model model, HttpSession session) {
        Product product = productService.findByIdWithAllRelations(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));

        // Загружаем значения атрибутов
        Map<Attribute, String> productAttributes = attributeService.getProductAttributes(product);
        model.addAttribute("product", product);
        model.addAttribute("availabilities", ProductAvailability.values());
        model.addAttribute("productAttributes", productAttributes);
        model.addAttribute("foreignAttributeCount", attributeRemapService.countForeignValues(id));
        model.addAttribute("returnUrl", getReturnUrl(session));

        return "admin/products/show";
    }

    // Обновляем метод создания товара
    @PostMapping
    public String create(@RequestParam String name,
                         @RequestParam String title,
                         @RequestParam(required = false) String shortDescription,
                         @RequestParam(required = false) String description,
                         @RequestParam(required = false) String sku,
                         @RequestParam BigDecimal price,
                         @RequestParam String currency,
                         @RequestParam(defaultValue = "true") boolean active,
                         @RequestParam(defaultValue = "IN_STOCK") ProductAvailability availability,
                         @RequestParam(required = false) List<Long> categoryIds,
                         @RequestParam(required = false) List<MultipartFile> images,
                         @RequestParam(required = false) List<String> imageAlts,
                         @RequestParam(required = false) List<Integer> imageSortOrders,
                         @RequestParam(required = false) ProductType productType,
                         @RequestParam(required = false) List<String> parsedImageUrls,
                         @AuthenticationPrincipal UserDetails userDetails,
                         HttpSession session, RedirectAttributes redirectAttributes) {

        log.info("Creating product: {}", name);
        log.info("Received {} images, {} parsed URLs",
                images != null ? images.size() : 0,
                parsedImageUrls != null ? parsedImageUrls.size() : 0);

        Long currentUserId = currentUserService.findCurrentUser(userDetails)
                .map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));

        List<Long> normalizedCategoryIds;
        try {
            normalizedCategoryIds = productService.normalizeCategoryIds(categoryIds);
        } catch (ValidationException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/products/new";
        }

        Product product = Product.builder()
                .name(name)
                .title(title)
                .shortDescription(shortDescription)
                .description(description)
                .sku(sku)
                .price(price)
                .currency(currency)
                .active(active)
                .availability(availability != null ? availability : ProductAvailability.IN_STOCK)
                .createdByUserId(currentUserId)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .categories(new HashSet<>())
                .images(new HashSet<>())
                .views(0L)
                .productType(productType)
                .build();

        // Устанавливаем категории
        if (!normalizedCategoryIds.isEmpty()) {
            Set<Category> categories = new HashSet<>(categoryService.findByIds(normalizedCategoryIds));
            product.setCategories(categories);
        }

        // Сохраняем товар, чтобы получить ID
        Product savedProduct;
        try {
            savedProduct = productService.saveEntity(product);
        } catch (DuplicateSkuException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/products/new";
        }
        log.info("Product saved with ID: {}", savedProduct.getId());

        // Сохраняем изображения
        boolean hasUploadedFiles = images != null && !images.isEmpty() && !images.get(0).isEmpty();

        if (hasUploadedFiles) {
            // Пользователь сам загрузил файлы с компьютера
            saveProductImages(savedProduct, images, imageAlts, imageSortOrders);
        } else if (parsedImageUrls != null && !parsedImageUrls.isEmpty()) {
            // Скачиваем все картинки из карусели
            List<MultipartFile> downloadedFiles = new ArrayList<>();

            for (int i = 0; i < parsedImageUrls.size(); i++) {
                String imgUrl = parsedImageUrls.get(i);
                try (InputStream in = new URL(imgUrl).openStream()) {
                    byte[] content = in.readAllBytes();
                    // Используем наш Custom класс
                    downloadedFiles.add(new CustomMultipartFile("images", "parsed-image-" + i + ".jpg", "image/jpeg", content));
                } catch (Exception e) {
                    log.error("Не удалось скачать картинку парсера: " + imgUrl, e);
                }
            }

            if (!downloadedFiles.isEmpty()) {
                saveProductImages(savedProduct, downloadedFiles, null, null);
            }
        }

        productService.saveEntity(savedProduct);
        log.info("Product created successfully");

        redirectAttributes.addFlashAttribute("message", "Товар успешно создан!");
        return "redirect:" + getReturnUrl(session);
    }

    private void downloadAndSaveParsedImages(Product product, List<String> imageUrls) {
        List<MultipartFile> downloadedFiles = new ArrayList<>();
        int maxImages = 10;

        for (int i = 0; i < Math.min(imageUrls.size(), maxImages); i++) {
            String imgUrl = imageUrls.get(i);
            try {
                URL url = new URL(imgUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestMethod("GET");
                conn.connect();

                int contentLength = conn.getContentLength();
                if (contentLength < 10000) {
                    conn.disconnect();
                    continue;
                }

                try (InputStream in = conn.getInputStream()) {
                    byte[] content = in.readAllBytes();
                    String filename = "product-" + product.getSku() + "-" + (i + 1) + ".jpg";
                    downloadedFiles.add(new CustomMultipartFile(
                            "images", filename, "image/jpeg", content));
                }
                conn.disconnect();
            } catch (Exception e) {
                log.warn("Failed to download image {}: {}", imgUrl, e.getMessage());
            }
        }

        if (!downloadedFiles.isEmpty()) {
            saveProductImages(product, downloadedFiles, null, null);
            log.info("Downloaded {} parsed images", downloadedFiles.size());
        }
    }

    @GetMapping("/new")
    public String showCreateForm(@RequestParam(required = false) String parseUrl,
                                 Model model,
                                 HttpSession session) {
        Product product = new Product();
        product.setPrice(BigDecimal.ZERO);
        List<String> parsedImageUrls = new ArrayList<>();
        String parsedCategorySuggestion = null;

        if (parseUrl != null && !parseUrl.isEmpty()) {
            try {
                ParsedProductData parsedData = parserService.parse(parseUrl);

                product.setName(parsedData.getName());
                product.setSku(parsedData.getSku());
                if (parsedData.getPrice() != null) {
                    product.setPrice(parsedData.getPrice());
                }
                product.setDescription(parsedData.getDescription());
                product.setShortDescription(parsedData.getShortDescription());
                parsedImageUrls = parsedData.getImageUrls();
               // parsedCategorySuggestion = parsedData.getCategorySuggestion();

                model.addAttribute("message", "Товар успешно спарсен! Найдено фото: " + parsedImageUrls.size());
            } catch (Exception e) {
                model.addAttribute("error", "Ошибка парсинга: " + e.getMessage());
            }
        }

        model.addAttribute("product", product);
        model.addAttribute("parsedImageUrls", parsedImageUrls);
       // model.addAttribute("parsedCategorySuggestion", parsedCategorySuggestion);
        model.addAttribute("categories", categoryService.findAllCategories());
        model.addAttribute("allProductTypes", ProductType.values());
        model.addAttribute("availabilities", ProductAvailability.values());
        model.addAttribute("returnUrl", getReturnUrl(session));
        return "admin/products/new";
    }

    // Редактирование — форма
    @GetMapping("/{id}/edit")
    public String edit(@PathVariable Long id, Model model, HttpSession session) {
        // Используем метод с полной загрузкой
        Product product = productService.findByIdWithAllRelations(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));

        // «Подготовка формы редактирования товара» — две lookup-структуры:
        // preselect категорий (множество id) и текущие значения характеристик (id характеристики → значение)
        Set<Long> productCategoryIds = product.getCategories().stream()
                .map(Category::getId)
                .collect(Collectors.toSet());

        Map<Long, String> currentValues = product.getAttributeValues().stream()
                .collect(Collectors.toMap(
                        av -> av.getAttribute().getId(),
                        ProductAttributeValue::getValue)
                );

        // Отладочный вывод
        log.debug("=== DEBUG EDIT PRODUCT ===");
        log.debug("Product ID: " + product.getId());
        log.debug("Product categories count: " + product.getCategories().size());
        log.debug("Product category IDs: " + productCategoryIds);
        log.debug("Attribute values count: " + product.getAttributeValues().size());
        log.debug("CurrentValues map: " + currentValues);
        product.getAttributeValues().forEach(av ->
                log.debug("Attr: " + av.getAttribute().getName() + " = " + av.getValue())
        );

        model.addAttribute("product", product);
        model.addAttribute("categories", categoryService.findAllCategories());
        model.addAttribute("productCategoryIds", productCategoryIds);
        model.addAttribute("currentValues", currentValues);
        model.addAttribute("allProductTypes", ProductType.values());
        model.addAttribute("availabilities", ProductAvailability.values());
        model.addAttribute("returnUrl", getReturnUrl(session));
        return "admin/products/edit";
    }

    // ============ ОБНОВЛЕНИЕ ОСНОВНОЙ ИНФОРМАЦИИ (БЕЗ MULTIPART) ============
    @PostMapping("/{id}/update-info")
    public String updateProductInfo(
            @PathVariable Long id,
            @RequestParam String name,
            @RequestParam String title,
            @RequestParam(required = false) String shortDescription,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) String sku,
            @RequestParam BigDecimal price,
            @RequestParam String currency,
            @RequestParam(defaultValue = "false") boolean active,
            @RequestParam(required = false) ProductAvailability availability,
            @RequestParam(required = false) List<Long> categoryIds,
            @RequestParam(required = false) ProductType productType,
            @AuthenticationPrincipal UserDetails userDetails,
            RedirectAttributes redirectAttributes) {

        Long currentUserId = currentUserService.findCurrentUser(userDetails)
                .map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));

        try {
            log.info("=== ОБНОВЛЕНИЕ ОСНОВНОЙ ИНФОРМАЦИИ ТОВАРА {} ===", id);

            Product product = productService.findByIdWithAllRelations(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"));

            // Обновляем основные поля
            product.setName(name);
            product.setTitle(title);
            product.setShortDescription(shortDescription);
            product.setDescription(description);
            product.setSku(sku);
            product.setPrice(price);
            product.setUpdatedByUserId(currentUserId);
            product.setCurrency(currency);
            product.setActive(active);
            if (availability != null) {
                product.setAvailability(availability);
            }
            product.setProductType(productType);
            product.setUpdatedAt(Instant.now());

            // Обновляем категории
            List<Long> normalizedCategoryIds = productService.normalizeCategoryIds(categoryIds);
            Set<Category> newCategories = normalizedCategoryIds.isEmpty()
                    ? new HashSet<>()
                    : new HashSet<>(categoryService.findByIds(normalizedCategoryIds));
            if (product.getCategories() == null) {
                product.setCategories(newCategories);
            } else {
                product.getCategories().clear();
                product.getCategories().addAll(newCategories);
            }

            productService.saveEntity(product);

            redirectAttributes.addFlashAttribute("message", "Основная информация товара успешно обновлена");

        } catch (Exception e) {
            log.error("Ошибка при обновлении информации товара", e);
            redirectAttributes.addFlashAttribute("error", "Ошибка: " + e.getMessage());
        }

        return "redirect:/admin/products/" + id + "#main-info";
    }

    @PostMapping("/{id}/availability")
    public String updateAvailability(
            @PathVariable Long id,
            @RequestParam ProductAvailability availability,
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestHeader(value = "Referer", required = false) String referer,
            RedirectAttributes redirectAttributes) {
        Long currentUserId = requireCurrentUserId(userDetails);
        try {
            productService.updateAvailability(id, availability, currentUserId);
            redirectAttributes.addFlashAttribute("message", "Статус наличия обновлён");
        } catch (ValidationException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + resolveLocalReturnUrl(referer, "/admin/products/" + id);
    }

    private String resolveLocalReturnUrl(String referer, String fallback) {
        if (referer == null || referer.isBlank()) {
            return fallback;
        }
        try {
            URI uri = URI.create(referer);
            String path = uri.getRawPath();
            if (path == null || !path.startsWith("/") || path.startsWith("//")) {
                return fallback;
            }
            return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    @GetMapping("/{id}/product-type")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> getProductType(@PathVariable Long id) {
        ProductType productType = productService.findProductType(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("productType", productType == null ? null : productType.name());
        return ResponseEntity.ok(body);
    }

    @PostMapping("/{id}/product-type")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateProductType(
            @PathVariable Long id,
            @RequestBody(required = false) ProductTypeUpdateRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        Long currentUserId = requireCurrentUserId(userDetails);
        try {
            ProductType productType = parseProductType(request == null ? null : request.productType());
            productService.updateProductType(id, productType, currentUserId);
            return ResponseEntity.ok(Map.of("productType", productType.name()));
        } catch (ValidationException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    private static ProductType parseProductType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ValidationException("Тип товара обязателен");
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return ProductType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new ValidationException("Неизвестный тип товара: " + raw.trim());
        }
    }

    @GetMapping("/{id}/categories")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> getCategories(@PathVariable Long id) {
        return ResponseEntity.ok(Map.of("categoryIds", productService.findCategoryIds(id)));
    }

    @PostMapping("/{id}/categories")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateCategories(
            @PathVariable Long id,
            @RequestBody(required = false) ProductCategoryUpdateRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        Long currentUserId = requireCurrentUserId(userDetails);
        try {
            if (request == null || request.categoryIds() == null) {
                throw new ValidationException("Поле categoryIds обязательно");
            }
            List<Long> categoryIds = productService.updateCategories(id, request.categoryIds(), currentUserId);
            long foreignCount = attributeRemapService.countForeignValues(id);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("categoryIds", categoryIds);
            body.put("foreignCount", foreignCount);
            return ResponseEntity.ok(body);
        } catch (ValidationException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/{id}/categories/remap")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> remapCategories(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {
        Long currentUserId = requireCurrentUserId(userDetails);
        try {
            AttributeRemapService.Result result = attributeRemapService.remap(id, currentUserId);
            long remainingForeign = attributeRemapService.countForeignValues(id);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("moved", result.moved());
            body.put("remainingForeign", remainingForeign);
            return ResponseEntity.ok(body);
        } catch (ValidationException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // ============ ОБНОВЛЕНИЕ ИЗОБРАЖЕНИЙ (С MULTIPART) ============
    @PostMapping("/{id}/update-images")
    public String updateProductImages(
            @PathVariable Long id,

            // Новые изображения
            @RequestParam(required = false) List<MultipartFile> newImages,
            @RequestParam(required = false) List<String> newImageAlts,
            @RequestParam(required = false) List<Integer> newImageOrders,

            // Существующие изображения (alt и order)
            @RequestParam(required = false) Map<String, String> allParams,

            // ID для удаления
            @RequestParam(required = false) List<Long> deleteImageIds,
            @AuthenticationPrincipal UserDetails userDetails,
            RedirectAttributes redirectAttributes) {

        Long currentUserId = currentUserService.findCurrentUser(userDetails)
                .map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));

        try {
            log.info("=== ОБНОВЛЕНИЕ ИЗОБРАЖЕНИЙ ТОВАРА {} ===", id);
            log.info("Новых изображений: {}", newImages != null ? newImages.size() : 0);
            log.info("Удаление изображений: {}", deleteImageIds);

            Product product = productService.findByIdWithAllRelations(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Товар не найден"));

            // 1. УДАЛЯЕМ ОТМЕЧЕННЫЕ ИЗОБРАЖЕНИЯ
            if (deleteImageIds != null && !deleteImageIds.isEmpty()) {
                removeImages(product, deleteImageIds);
            }

            // 2. ОБНОВЛЯЕМ ALT И ORDER СУЩЕСТВУЮЩИХ ИЗОБРАЖЕНИЙ
            if (allParams != null && product.getImages() != null) {
                for (ProductImage image : product.getImages()) {
                    // Обновляем alt
                    String altKey = "imageAlt_" + image.getId();
                    if (allParams.containsKey(altKey)) {
                        String newAlt = allParams.get(altKey);
                        image.setAlt(newAlt);
                        log.info("Изображение {}: alt обновлен на '{}'", image.getId(), newAlt);
                    }

                    // Обновляем order
                    String orderKey = "imageOrder_" + image.getId();
                    if (allParams.containsKey(orderKey)) {
                        try {
                            int newOrder = Integer.parseInt(allParams.get(orderKey));
                            image.setSortOrder(newOrder);
                            log.info("Изображение {}: order обновлен на {}", image.getId(), newOrder);
                        } catch (NumberFormatException e) {
                            log.warn("Неверный формат order для изображения {}: {}",
                                    image.getId(), allParams.get(orderKey));
                        }
                    }
                }
            }

            // 3. ДОБАВЛЯЕМ НОВЫЕ ИЗОБРАЖЕНИЯ
            if (newImages != null && !newImages.isEmpty()) {
                addNewImages(product, newImages, newImageAlts, newImageOrders);
            }

            product.setUpdatedByUserId(currentUserId);

            // Сохраняем товар (изменения в изображениях сохранятся каскадно)
            productService.saveEntity(product);

            redirectAttributes.addFlashAttribute("message",
                    String.format("Изображения обновлены. Добавлено: %d, Удалено: %d",
                            newImages != null ? newImages.stream().filter(f -> !f.isEmpty()).count() : 0,
                            deleteImageIds != null ? deleteImageIds.size() : 0));

        } catch (Exception e) {
            log.error("Ошибка при обновлении изображений товара", e);
            redirectAttributes.addFlashAttribute("error", "Ошибка при обновлении изображений: " + e.getMessage());
        }

        return "redirect:/admin/products/" + id + "#images";
    }

    @PostMapping("/{id}/images/order")
    @ResponseBody
    public ResponseEntity<?> updateImagesOrder(@PathVariable Long id,
                                               @RequestBody List<ImageOrderDto> orderData) {
        try {
            log.info("Обновление порядка изображений для товара {}: {}", id, orderData);
            imageStorageService.updateImageOrder(orderData);
            return ResponseEntity.ok().body(Map.of("success", true, "message", "Порядок изображений обновлен"));
        } catch (Exception e) {
            log.error("Ошибка при обновлении порядка изображений", e);
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // МЕТОД ДЛЯ УДАЛЕНИЯ ИЗОБРАЖЕНИЙ
    private void removeImages(Product product, List<Long> imageIds) {
        log.info("Удаление изображений: {}", imageIds);

        // Создаем копию для безопасной итерации
        Set<ProductImage> imagesToRemove = new HashSet<>();

        for (ProductImage image : product.getImages()) {
            if (imageIds.contains(image.getId())) {
                imagesToRemove.add(image);
            }
        }

        // Удаляем из коллекции и с диска
        for (ProductImage image : imagesToRemove) {
            try {
                // Удаляем файл с диска
                imageStorageService.deleteImage(image.getUrl());
                // Удаляем из коллекции
                product.getImages().remove(image);
                log.info("Изображение {} удалено", image.getId());
            } catch (Exception e) {
                log.error("Ошибка при удалении изображения {}: {}", image.getId(), e.getMessage());
            }
        }
    }

    // МЕТОД ДЛЯ ДОБАВЛЕНИЯ НОВЫХ ИЗОБРАЖЕНИЙ
    private void addNewImages(Product product, List<MultipartFile> files,
                              List<String> alts, List<Integer> orders) {

        for (int i = 0; i < files.size(); i++) {
            MultipartFile file = files.get(i);

            if (file != null && !file.isEmpty() && imageStorageService.isImage(file)) {
                try {
                    log.info("Сохранение изображения: {}", file.getOriginalFilename());

                    // Сохраняем изображение
                    ProductImage newImage = imageStorageService.saveImage(file, product.getTitle());
                    newImage.setProduct(product);

                    // Устанавливаем описание (alt)
                    if (alts != null && i < alts.size()) {
                        newImage.setAlt(alts.get(i));
                    }

                    // Устанавливаем порядок
                    int order = 0;
                    if (orders != null && i < orders.size()) {
                        order = orders.get(i);
                    }
                    newImage.setSortOrder(Math.max(1, order));

                    // Добавляем в коллекцию
                    if (product.getImages() == null) {
                        product.setImages(new HashSet<>());
                    }
                    product.getImages().add(newImage);

                    log.info("Изображение сохранено: {}", newImage.getUrl());

                } catch (Exception e) {
                    log.error("Ошибка при сохранении изображения {}: {}",
                            file.getOriginalFilename(), e.getMessage());
                }
            }
        }
    }

    // Удаление
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, HttpSession session) {
        productService.deleteEntity(id);
        return "redirect:" + getReturnUrl(session);
    }

    private void saveProductImages(Product product, List<MultipartFile> images,
                                   List<String> alts, List<Integer> sortOrders) {
        log.info("Starting to save {} images for product: {}", images.size(), product.getTitle());

        for (int i = 0; i < images.size(); i++) {
            MultipartFile file = images.get(i);
            log.info("Processing image {}: {} (size: {})",
                    i, file.getOriginalFilename(), file.getSize());

            if (!file.isEmpty() && imageStorageService.isImage(file)) {
                try {
                    ProductImage productImage = imageStorageService.saveImage(file, product.getTitle());
                    log.info("Image saved: {}", productImage.getUrl());

                    // Устанавливаем дополнительные параметры
                    if (alts != null && i < alts.size() && alts.get(i) != null && !alts.get(i).isEmpty()) {
                        productImage.setAlt(alts.get(i));
                    }

                    if (sortOrders != null && i < sortOrders.size()) {
                        productImage.setSortOrder(sortOrders.get(i));
                    } else {
                        // Автоматически устанавливаем порядок
                        productImage.setSortOrder(product.getImages().size() + 1);
                    }

                    productImage.setProduct(product);
                    product.getImages().add(productImage); // Добавляем в существующую коллекцию
                    log.info("ProductImage entity created and added to product");

                } catch (Exception e) {
                    log.error("Error saving image {}: {}", file.getOriginalFilename(), e.getMessage(), e);
                }
            } else {
                log.warn("Image {} is empty or not an image", file.getOriginalFilename());
            }
        }
    }

    @GetMapping("/{id}/specifications")
    public String specificationsForm(@PathVariable Long id, Model model, HttpSession session) {
        Product product = productService.findWithDetailsById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        // Получаем атрибуты всех категорий товара
        Set<Attribute> allAttributes = product.getCategories().stream()
                .flatMap(category -> category.getAttributes().stream())
                .collect(Collectors.toSet());

        // Получаем текущие значения как Map<Long, String>
        Map<Long, String> currentValues = product.getAttributeValues().stream()
                .collect(Collectors.toMap(
                        av -> av.getAttribute().getId(),
                        ProductAttributeValue::getValue
                ));
        log.info("Current values: {}", currentValues);

        List<ProductAttributeValue> foreignValues = attributeRemapService.findForeignValues(id);
        if (foreignValues == null) {
            foreignValues = List.of();
        }

        model.addAttribute("product", product);
        model.addAttribute("attributes", allAttributes);
        model.addAttribute("currentValues", currentValues); // Это Map<Long, String>
        model.addAttribute("foreignValues", foreignValues);
        model.addAttribute("foreignAttributeCount", foreignValues.size());
        model.addAttribute("returnUrl", getReturnUrl(session));

        return "admin/products/specifications";
    }

    @PostMapping("/{id}/specifications")
    public String saveSpecifications(@PathVariable Long id,
                                     @RequestParam Map<String, String> allParams,
                                     @AuthenticationPrincipal UserDetails userDetails,
                                     RedirectAttributes redirectAttributes) {
        Long currentUserId = currentUserService.findCurrentUser(userDetails)
                .map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));

        try {
            Product product = productService.findWithDetailsById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

            // Фильтруем только параметры атрибутов
            Map<Long, String> attributeValues = allParams.entrySet().stream()
                    .filter(entry -> entry.getKey().startsWith("attr_"))
                    .filter(entry ->
                            entry.getValue() != null && !entry.getValue().trim().isEmpty()) // ← Игнорируем пустые
                    .collect(Collectors.toMap(
                            entry -> Long.parseLong(entry.getKey().substring(5)),
                            Map.Entry::getValue
                    ));

            product.setUpdatedByUserId(currentUserId);
            attributeService.saveProductAttributes(product, attributeValues);

            redirectAttributes.addFlashAttribute("successMessage",
                    "Характеристики товара успешно сохранены");

        } catch (ValidationException e) {
            // Возвращаем на форму с ошибкой
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());

            // Также сохраняем введенные значения для повторного отображения
            redirectAttributes.addFlashAttribute("submittedValues", allParams);

            return "redirect:/admin/products/" + id + "/specifications";

        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Ошибка при сохранении характеристик: " + e.getMessage());
        }

        return "redirect:/admin/products/" + id;
    }

    /** Перенос значений с атрибутов «чужих» категорий на атрибуты текущих. Только по кнопке: форма характеристик его не вызывает. */
    @PostMapping("/{id}/specifications/remap")
    public String remapSpecifications(@PathVariable Long id,
                                      @AuthenticationPrincipal UserDetails userDetails,
                                      RedirectAttributes redirectAttributes) {
        Long currentUserId = currentUserService.findCurrentUser(userDetails)
                .map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        try {
            AttributeRemapService.Result result = attributeRemapService.remap(id, currentUserId);
            if (result.nothingToDo()) {
                redirectAttributes.addFlashAttribute("successMessage", "Переносить нечего");
            } else {
                StringBuilder message = new StringBuilder("Характеристики перенесены: ").append(result.moved());
                if (result.dropped() > 0) {
                    message.append(". Не перенесено из-за уже заполненных значений: ").append(result.dropped());
                }
                redirectAttributes.addFlashAttribute("successMessage", message.toString());
            }
        } catch (ValidationException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/products/" + id;
    }

    private Long requireCurrentUserId(UserDetails userDetails) {
        return currentUserService.findCurrentUser(userDetails)
                .map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
    }

    private String getReturnUrl(HttpSession session) {
        String url = (String) session.getAttribute("productAdminListUrl");
        // Если в сессии ничего нет (например, сессия истекла), возвращаем дефолтный путь
        return (url != null && !url.isEmpty()) ? url : "/admin/products";
    }

}
