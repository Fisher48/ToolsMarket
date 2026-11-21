package ru.fisher.ToolsMarket.supplierimport.model;

public enum ImportItemStatus {
    /** Ещё не обработана воркером. */
    PENDING("Ожидает", "secondary"),
    /** Отфильтрована по стоп-слову (тип товара). */
    SKIPPED("Пропущено", "secondary"),
    /** Запчасть: первое слово — «запчастное», дальше стоп-слово. Показывается в отчёте отдельно. */
    SKIPPED_PART("Запчасть, пропущено", "secondary"),
    /** Ни на «своём», ни на остальных сайтах товар не найден. */
    NOT_FOUND("Не найдено", "dark"),
    FOUND("Найдено", "info text-dark"),
    ERROR("Ошибка", "danger");

    private final String label;
    private final String badge;

    ImportItemStatus(String label, String badge) {
        this.label = label;
        this.badge = badge;
    }

    public String getLabel() {
        return label;
    }

    public String getBadge() {
        return badge;
    }
}
