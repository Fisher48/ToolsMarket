package ru.fisher.ToolsMarket.supplierimport.category;

/**
 * Категория в снимке дерева (без обращения к БД).
 *
 * @param parentId     null у категорий 0 уровня
 * @param productCount сколько товаров лежит непосредственно в этой категории
 */
public record CategoryNode(long id, String name, Long parentId, int productCount) {
}
