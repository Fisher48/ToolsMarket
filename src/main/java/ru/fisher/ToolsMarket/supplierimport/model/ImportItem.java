package ru.fisher.ToolsMarket.supplierimport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Одна позиция Excel-списка и результат её обработки. Каталог (product, category, attribute)
 * при обработке не меняется: всё лежит здесь до «Применить».
 */
@Entity
@Table(name = "import_item")
@Getter
@Setter
@NoArgsConstructor
public class ImportItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "row_num", nullable = false)
    private int rowNum;

    @Column(name = "raw_text", nullable = false, length = 1024)
    private String rawText;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private Route route;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ImportItemStatus status = ImportItemStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private ImportDecision decision;

    @Column(nullable = false)
    private boolean approved;

    @Column(nullable = false)
    private boolean rejected;

    @Column(name = "product_id")
    private Long productId;

    @Column(length = 100)
    private String sku;

    /** Артикул или модель из колонки B списка поставщика. */
    @Column(name = "source_sku", length = 100)
    private String sourceSku;

    /** true — B повторяется у нескольких строк и является моделью, а не уникальным артикулом. */
    @Column(name = "source_sku_is_model", nullable = false)
    private boolean sourceSkuIsModel;

    @Column(length = 512)
    private String name;

    /** Название с сайта поставщика; у существующего товара может отличаться от нашего name. */
    @Column(name = "source_name", length = 512)
    private String sourceName;

    @Column(name = "source_url", length = 1024)
    private String sourceUrl;

    @Column(name = "source_site", length = 100)
    private String sourceSite;

    @Column(name = "current_price", precision = 12, scale = 2)
    private BigDecimal currentPrice;

    @Column(name = "official_price", precision = 12, scale = 2)
    private BigDecimal officialPrice;

    @Column(name = "proposed_price", precision = 12, scale = 2)
    private BigDecimal proposedPrice;

    /** Цена, которую утвердил админ; по умолчанию равна proposedPrice. */
    @Column(name = "final_price", precision = 12, scale = 2)
    private BigDecimal finalPrice;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "price_evidence", columnDefinition = "jsonb")
    private List<PriceOffer> priceEvidence;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<String> breadcrumbs;

    @Column(name = "category_id")
    private Long categoryId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "category_proposal", columnDefinition = "jsonb")
    private CategoryProposal categoryProposal;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<SpecValue> specs;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "image_urls", columnDefinition = "jsonb")
    private List<String> imageUrls;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String message;

    @Column(name = "applied_at")
    private Instant appliedAt;
}
