package ru.fisher.ToolsMarket.models;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.BatchSize;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Entity
@Table(name = "product")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 512)
    private String name; // Название товара

    @Column(nullable = false, length = 512, unique = true)
    private String title; // Используется для человеко-читаемого URL

    @Column(length = 1024)
    private String shortDescription;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(unique = true, length = 100)
    private String sku; // Артикул

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price = BigDecimal.ZERO; // Цена

    @Column(nullable = false, length = 3)
    private String currency = "RUB"; // Валюта

    @Column(nullable = false)
    private boolean active = true; // Доступность

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @Builder.Default
    private ProductAvailability availability = ProductAvailability.IN_STOCK;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", length = 50)
    @Builder.Default
    private ProductType productType = ProductType.OTHER;

    @ManyToMany
    @JoinTable(
            name = "product_category",
            joinColumns = @JoinColumn(name = "product_id"),
            inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    @Size(max = 1, message = "Товар может быть только в одной категории")
    private Set<Category> categories = new HashSet<>();

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    // Страницы списка (поиск, каталог) показывают много товаров сразу: без батча
    // каждое обращение к getImages() — отдельный запрос (N+1)
    @BatchSize(size = 50)
    private Set<ProductImage> images = new LinkedHashSet<>();

    @Column(name = "created_by_user_id")
    private Long createdByUserId;

    @Column(name = "updated_by_user_id")
    private Long updatedByUserId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    @BatchSize(size = 50)
    private Set<ProductAttributeValue> attributeValues = new LinkedHashSet<>();

    @Column(nullable = false)
    private Long views = 0L; // Количество просмотров

    // Карточка-источник на сайте поставщика (заполняет импорт из Excel-списка)
    @Column(name = "source_url", length = 1024)
    private String sourceUrl;

    @Column(name = "source_site", length = 100)
    private String sourceSite;

    @Column(name = "source_checked_at")
    private Instant sourceCheckedAt;

    public Product(String sku, String title, BigDecimal price) {
        this.sku = sku;
        this.title = title;
        this.price = price;
    }

    // Вспомогательный метод для получения значения атрибута
    public String getAttributeValue(String attributeName) {
        return attributeValues.stream()
                .filter(av -> av.getAttribute().getName().equals(attributeName))
                .map(ProductAttributeValue::getValue)
                .findFirst()
                .orElse(null);
    }

    // Метод для увеличения счетчика
    public void incrementViews() {
        this.views++;
    }

}
