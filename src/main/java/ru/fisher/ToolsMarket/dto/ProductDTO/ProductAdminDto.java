package ru.fisher.ToolsMarket.dto.ProductDTO;

import lombok.AllArgsConstructor;
import lombok.Getter;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.models.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Getter
@AllArgsConstructor
public class ProductAdminDto {
    private Long id;
    private String name;
    private String title;
    private String sku;
    private BigDecimal price;
    private boolean active;
    private ProductAvailability availability;
    private ProductType productType;
    private List<String> categories;
    private List<Long> categoryIds;
    private Instant createdAt;

    private Long createdByUserId;
    private String createdByUserName;

    private Long updatedByUserId;
    private String updatedByUserName;

    public String getProductType() {
        return productType != null ? productType.getDisplayName() : "—";
    }

    public String getProductTypeCode() {
        return productType != null ? productType.name() : null;
    }
}
