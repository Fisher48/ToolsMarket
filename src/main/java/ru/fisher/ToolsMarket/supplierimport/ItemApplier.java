package ru.fisher.ToolsMarket.supplierimport;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductImage;
import ru.fisher.ToolsMarket.models.ProductType;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.attribute.ProductAttributeWriter;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryProvisioner;
import ru.fisher.ToolsMarket.supplierimport.category.Slugs;
import ru.fisher.ToolsMarket.supplierimport.model.CategoryProposal;
import ru.fisher.ToolsMarket.supplierimport.model.ImportDecision;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItem;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Записывает утверждённую позицию в каталог. Каждая позиция — отдельная короткая транзакция,
 * картинки скачиваются до неё: сеть не держит транзакцию, а сбой одной позиции не откатывает соседей.
 * Существующим товарам обновляются цена, ссылка, непустое название/описание и характеристики;
 * категория и уже загруженные картинки не меняются.
 */
@Slf4j
@Component
public class ItemApplier {

    private static final int MAX_ERROR_LENGTH = 500;
    private static final int MAX_TITLE = 500;
    private static final int MAX_NAME = 512;
    private static final int MAX_SHORT_DESCRIPTION = 300;
    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999");

    /** Кэш на один прогон «Применить»: одинаковые предложения категорий создаются один раз. */
    public static class Context {
        private final Map<CategoryProposal, Long> createdCategories = new HashMap<>();
        private Long otherCategoryId;
    }

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final CategoryProvisioner provisioner;
    private final ProductAttributeWriter attributeWriter;
    private final ImageDownloader imageDownloader;
    private final ProductLookup lookup;
    private final TransactionTemplate tx;
    private final int maxImages;

    public ItemApplier(ProductRepository products,
                       CategoryRepository categories,
                       CategoryProvisioner provisioner,
                       ProductAttributeWriter attributeWriter,
                       ImageDownloader imageDownloader,
                       ProductLookup lookup,
                       PlatformTransactionManager transactionManager,
                       @Value("${app.supplier-import.max-images:10}") int maxImages) {
        this.products = products;
        this.categories = categories;
        this.provisioner = provisioner;
        this.attributeWriter = attributeWriter;
        this.imageDownloader = imageDownloader;
        this.lookup = lookup;
        this.tx = new TransactionTemplate(transactionManager);
        this.maxImages = maxImages;
    }

    /**
     * Применимы позиции, которые можно записывать без вопросов (решения AUTO_UPDATE, NEW, UNCHANGED)
     * и утверждённые вручную. Отклонённые, уже применённые и позиции с ошибкой пропускаются.
     */
    public static boolean isApplicable(ImportItem item) {
        if (item.isRejected() || item.getAppliedAt() != null || item.getStatus() != ImportItemStatus.FOUND) {
            return false;
        }
        if (item.isApproved()) {
            return true;
        }
        ImportDecision decision = item.getDecision();
        return decision == ImportDecision.AUTO_UPDATE || decision == ImportDecision.NEW
                || (decision == ImportDecision.UNCHANGED && item.getProductId() != null);
    }

    /** Записывает позицию. Сбой не бросается наружу: позиция получает статус ERROR и текст причины. */
    public void apply(ImportItem item, Long userId, Context context) {
        try {
            if (item.getProductId() != null) {
                updateExisting(item, userId);
            } else {
                item.setProductId(createNew(item, userId, context));
            }
            item.setAppliedAt(Instant.now());
        } catch (Exception e) {
            log.warn("Позиция {} (строка {}) не применена", item.getId(), item.getRowNum(), e);
            item.setStatus(ImportItemStatus.ERROR);
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            item.setMessage("Не применено: " + truncate(message, MAX_ERROR_LENGTH));
        }
    }

    // ---------- Существующий товар ----------

    private void updateExisting(ImportItem item, Long userId) {
        BigDecimal newPrice = priceToApply(item);
        boolean needImages = item.getImageUrls() != null && !item.getImageUrls().isEmpty()
                && lookup.imageCount(item.getProductId()) == 0;
        List<ProductImage> images = needImages
                ? imageDownloader.download(limit(item.getImageUrls()), item.getSku(), item.getName())
                : List.of();

        tx.executeWithoutResult(status -> {
            Product product = products.findById(item.getProductId())
                    .orElseThrow(() -> new IllegalStateException("Товар удалён после обработки"));
            boolean changed = false;
            if (newPrice != null && product.getPrice().compareTo(newPrice) != 0) {
                product.setPrice(newPrice);
                changed = true;
            }
            changed |= applyName(product, item);
            changed |= applyDescription(product, item);
            changed |= applySpecs(product, item);
            if (changed) {
                product.setUpdatedAt(Instant.now());
                product.setUpdatedByUserId(userId);
            }
            applySource(product, item);
            attachImages(product, images);
            products.save(product);
        });
    }

    /** null — цену менять не нужно. */
    private BigDecimal priceToApply(ImportItem item) {
        boolean wantsPrice = item.isApproved() || item.getDecision() == ImportDecision.AUTO_UPDATE
                || item.getDecision() == ImportDecision.NEEDS_APPROVAL || item.getDecision() == ImportDecision.MANUAL_PRICE;
        if (!wantsPrice) {
            return null;
        }
        BigDecimal price = item.getFinalPrice() != null ? item.getFinalPrice() : item.getProposedPrice();
        validatePrice(price);
        return price;
    }

    // ---------- Новый товар ----------

    private Long createNew(ImportItem item, Long userId, Context context) {
        if (item.getSku() == null || item.getSku().isBlank()) {
            throw new IllegalStateException("Нет артикула");
        }
        if (item.getName() == null || item.getName().isBlank()) {
            throw new IllegalStateException("Нет названия");
        }
        BigDecimal price = item.getFinalPrice() != null ? item.getFinalPrice() : item.getProposedPrice();
        validatePrice(price);
        if (products.existsBySku(item.getSku())) {
            throw new IllegalStateException("Товар с артикулом " + item.getSku() + " уже есть");
        }

        Long categoryId = resolveCategory(item, context);
        List<ProductImage> images = imageDownloader.download(limit(item.getImageUrls()), item.getSku(), item.getName());

        return tx.execute(status -> {
            Category category = categories.findById(categoryId)
                    .orElseThrow(() -> new IllegalStateException("Категория удалена"));
            Instant now = Instant.now();
            Product product = new Product();
            product.setSku(item.getSku());
            product.setName(item.getName());
            product.setTitle(uniqueTitle(item.getName(), item.getSku()));
            product.setDescription(item.getDescription());
            product.setShortDescription(shortDescription(item.getDescription()));
            product.setPrice(price);
            product.setCurrency("RUB");
            product.setActive(true);
            product.setProductType(ProductType.OTHER);
            product.setCreatedByUserId(userId);
            product.setUpdatedByUserId(userId);
            product.setCreatedAt(now);
            product.setUpdatedAt(now);
            product.getCategories().add(category);
            applySource(product, item);
            attachImages(product, images);
            // Категория, созданная этим прогоном из предложения, получает картинку первого товара, если своей нет.
            if (!images.isEmpty() && category.getImageUrl() == null && context.createdCategories.containsValue(categoryId)) {
                category.setImageUrl(images.get(0).getUrl());
                category.setThumbnailUrl(images.get(0).getUrl());
            }
            Product saved = products.save(product);
            if (item.getSpecs() != null) {
                attributeWriter.write(saved, category, item.getSpecs(), ProductAttributeWriter.Mode.REPLACE);
            }
            return saved.getId();
        });
    }

    /**
     * Куда положить новый товар: категория из черновика, если она ещё лист; иначе создаётся по предложению;
     * иначе «Прочие». Подкатегории в категориях с товарами не создаются (проверяет {@link CategoryProvisioner}).
     */
    private Long resolveCategory(ImportItem item, Context context) {
        if (item.getCategoryId() != null && isPlaceable(item.getCategoryId())) {
            return item.getCategoryId();
        }
        CategoryProposal proposal = item.getCategoryProposal();
        if (proposal != null) {
            Long cached = context.createdCategories.get(proposal);
            if (cached == null) {
                Optional<Category> created = provisioner.createFromProposal(proposal);
                if (created.isPresent()) {
                    cached = created.get().getId();
                    context.createdCategories.put(proposal, cached);
                }
            }
            if (cached != null && isPlaceable(cached)) {
                return cached;
            }
        }
        if (context.otherCategoryId == null) {
            context.otherCategoryId = provisioner.ensureOther().getId();
        }
        return context.otherCategoryId;
    }

    /** Лист, не корень («Прочие» — исключение: это корень-лист, созданный специально для таких товаров). */
    private boolean isPlaceable(Long categoryId) {
        return tx.execute(status -> {
            Optional<Category> category = categories.findById(categoryId);
            if (category.isEmpty() || !categories.findByParentId(categoryId).isEmpty()) {
                return false;
            }
            Category c = category.get();
            return c.getParent() != null || CategoryProvisioner.OTHER_TITLE.equals(c.getTitle());
        });
    }

    // ---------- Общее ----------

    private void applySource(Product product, ImportItem item) {
        if (item.getSourceUrl() != null) {
            product.setSourceUrl(item.getSourceUrl());
            product.setSourceSite(item.getSourceSite());
            product.setSourceCheckedAt(Instant.now());
        }
    }

    /** Название с сайта заменяет наше, если оно непустое и отличается. */
    private static boolean applyName(Product product, ImportItem item) {
        String sourceName = item.getSourceName();
        if (sourceName == null || sourceName.isBlank()) {
            return false;
        }
        String name = truncate(sourceName.trim(), MAX_NAME);
        if (name.equals(product.getName())) {
            return false;
        }
        product.setName(name);
        return true;
    }

    /** Пустое описание с сайта не затирает наше; непустое заменяет вместе с кратким описанием. */
    private static boolean applyDescription(Product product, ImportItem item) {
        String description = item.getDescription();
        if (description == null || description.isBlank() || description.equals(product.getDescription())) {
            return false;
        }
        product.setDescription(description);
        product.setShortDescription(shortDescription(description));
        return true;
    }

    /** Характеристики с сайта заменяют прежние значения в категориях товара. */
    private boolean applySpecs(Product product, ImportItem item) {
        if (item.getSpecs() == null || item.getSpecs().isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (Category category : product.getCategories()) {
            changed |= attributeWriter.write(product, category, item.getSpecs(),
                    ProductAttributeWriter.Mode.REPLACE) > 0;
        }
        return changed;
    }

    private static void attachImages(Product product, List<ProductImage> images) {
        int sort = product.getImages().size();
        for (ProductImage image : images) {
            image.setProduct(product);
            image.setSortOrder(sort++);
            product.getImages().add(image);
        }
    }

    private List<String> limit(List<String> urls) {
        return urls == null ? List.of() : urls.stream().limit(maxImages).toList();
    }

    private static void validatePrice(BigDecimal price) {
        if (price == null || price.signum() <= 0) {
            throw new IllegalStateException("Не указана цена");
        }
        if (price.compareTo(MAX_PRICE) > 0) {
            throw new IllegalStateException("Цена слишком большая");
        }
    }

    /** slug названия + артикул: как у импортёров; артикул очищается от символов, ломающих адрес (например, «/»). */
    private String uniqueTitle(String name, String sku) {
        String slug = Slugs.of(name);
        if (slug.length() > 150) {
            slug = slug.substring(0, 150).replaceAll("_+$", "");
        }
        String safeSku = sku.replaceAll("[^\\p{L}\\p{N}._-]+", "_");
        String base = truncate((slug.isEmpty() ? "product" : slug) + "-" + safeSku, MAX_TITLE);
        String title = base;
        for (int i = 2; products.existsByTitle(title); i++) {
            title = base + "-" + i;
        }
        return title;
    }

    private static String shortDescription(String html) {
        if (html == null || html.isBlank()) {
            return null;
        }
        String text = Jsoup.parse(html).text().trim();
        if (text.isEmpty()) {
            return null;
        }
        return truncate(text, MAX_SHORT_DESCRIPTION);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
