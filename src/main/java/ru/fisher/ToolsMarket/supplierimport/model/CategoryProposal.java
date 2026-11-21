package ru.fisher.ToolsMarket.supplierimport.model;

/**
 * Предложение создать категорию (хранится в import_item.category_proposal).
 *
 * @param parentId    родитель новой категории; null — категория 0 уровня
 *                    (или родитель будет создан по {@code newRootName})
 * @param name        имя категории, в которую ляжет товар
 * @param newRootName если не null, сначала создаётся (или находится по имени) категория 0 уровня с таким именем,
 *                    и {@code name} создаётся внутри неё; {@code parentId} в этом случае игнорируется
 */
public record CategoryProposal(Long parentId, String name, String newRootName) {

    /** Новая категория внутри существующего родителя. */
    public static CategoryProposal under(Long parentId, String name) {
        return new CategoryProposal(parentId, name, null);
    }

    /** Новый корень и новый лист внутри него. */
    public static CategoryProposal newBranch(String rootName, String name) {
        return new CategoryProposal(null, name, rootName);
    }
}
