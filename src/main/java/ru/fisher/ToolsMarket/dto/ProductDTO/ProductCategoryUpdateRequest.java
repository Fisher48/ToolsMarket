package ru.fisher.ToolsMarket.dto.ProductDTO;

import java.util.List;

public record ProductCategoryUpdateRequest(List<Long> categoryIds) {
}
