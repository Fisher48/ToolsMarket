package ru.fisher.ToolsMarket.supplierimport.model;

/**
 * Предложение создать категорию (хранится в import_item.category_proposal).
 * parentId == null — категория 0 уровня.
 */
public record CategoryProposal(Long parentId, String name) {
}
