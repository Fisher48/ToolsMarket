package ru.fisher.ToolsMarket.supplierimport.model;

/** Что делать с найденной позицией при «Применить». */
public enum ImportDecision {
    /** Цена совпала с нашей, менять нечего. */
    UNCHANGED("Без изменений", "secondary"),
    /** Существующий товар, официальная цена выросла не более чем на заданный процент. */
    AUTO_UPDATE("Обновится", "success"),
    /** Существующий товар: цена снизилась / выросла сверх порога / сопоставление или цена неоднозначны. */
    NEEDS_APPROVAL("Нужно согласовать", "warning text-dark"),
    /** Новый товар с официальной ценой. */
    NEW("Новый", "primary"),
    /** Новый товар, цена не официальная или сопоставление неоднозначно. */
    NEW_NEEDS_APPROVAL("Новый, согласовать", "warning text-dark"),
    /** Цены нет, нужна ручная проверка. */
    MANUAL_PRICE("Нужна цена", "danger");

    private final String label;
    private final String badge;

    ImportDecision(String label, String badge) {
        this.label = label;
        this.badge = badge;
    }

    public String getLabel() {
        return label;
    }

    /** Модификатор цвета Bootstrap для бейджа (bg-…). */
    public String getBadge() {
        return badge;
    }
}
