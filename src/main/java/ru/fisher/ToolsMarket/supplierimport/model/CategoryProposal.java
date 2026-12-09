package ru.fisher.ToolsMarket.supplierimport.model;

import java.util.Objects;

/**
 * Предложение создать категорию (хранится в import_item.category_proposal).
 *
 * @param parentId    родитель новой категории; null — категория 0 уровня
 *                    (или родитель будет создан по {@code newRootName})
 * @param name        имя категории, в которую ляжет товар
 * @param newRootName если не null, сначала создаётся (или находится по имени) категория 0 уровня с таким именем,
 *                    и {@code name} создаётся внутри неё; {@code parentId} в этом случае игнорируется
 * @param accepted    админ подтвердил предложение; до общего «Применить» оно скрыто из списка
 */
public record CategoryProposal(Long parentId, String name, String newRootName, boolean accepted) {

    public CategoryProposal(Long parentId, String name, String newRootName) {
        this(parentId, name, newRootName, false);
    }

    /** Новая категория внутри существующего родителя. */
    public static CategoryProposal under(Long parentId, String name) {
        return new CategoryProposal(parentId, name, null);
    }

    /** Новый корень и новый лист внутри него. */
    public static CategoryProposal newBranch(String rootName, String name) {
        return new CategoryProposal(null, name, rootName);
    }

    /** То же предложение, но подтверждённое. */
    public CategoryProposal asAccepted() {
        return new CategoryProposal(parentId, name, newRootName, true);
    }

    /**
     * Сравнение без флага подтверждения: иначе после «ОК» группа перестала бы находиться
     * для последующих действий и могла бы раздвоиться при добавлении новых позиций.
     */
    public boolean sameTarget(CategoryProposal other) {
        return other != null
                && Objects.equals(parentId, other.parentId)
                && Objects.equals(name, other.name)
                && Objects.equals(newRootName, other.newRootName);
    }
}
