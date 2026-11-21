package ru.fisher.ToolsMarket.supplierimport.category;

import ru.fisher.ToolsMarket.supplierimport.model.CategoryProposal;

/**
 * Куда положить товар. Ровно одно из трёх:
 * существующая категория, предложение создать новую или «Прочие».
 */
public record CategoryResolution(Long categoryId, CategoryProposal proposal, String note) {

    /** Хвост сообщения позиции, когда товар уходит в «Прочие»; по нему пересчёт категорий убирает старую причину. */
    public static final String OTHER_SUFFIX = ": товар попадёт в «Прочие»";

    public static CategoryResolution existing(long categoryId) {
        return new CategoryResolution(categoryId, null, null);
    }

    public static CategoryResolution propose(CategoryProposal proposal) {
        return new CategoryResolution(null, proposal, null);
    }

    public static CategoryResolution other(String note) {
        return new CategoryResolution(null, null, note);
    }

    public String otherNote() {
        return note + OTHER_SUFFIX;
    }

    public boolean isExisting() {
        return categoryId != null;
    }

    public boolean isProposal() {
        return proposal != null;
    }

    public boolean isOther() {
        return categoryId == null && proposal == null;
    }
}
