package ru.fisher.ToolsMarket.supplierimport.model;

public enum ImportJobStatus {
    RUNNING("Обрабатывается", "primary"),
    PAUSED("Пауза", "warning text-dark"),
    READY("Готово к применению", "success"),
    APPLYING("Применяется", "primary"),
    APPLIED("Применено", "success"),
    FAILED("Сбой", "danger");

    private final String label;
    private final String badge;

    ImportJobStatus(String label, String badge) {
        this.label = label;
        this.badge = badge;
    }

    public String getLabel() {
        return label;
    }

    public String getBadge() {
        return badge;
    }

    /** Задание выполняется в фоне: страница опрашивает прогресс. */
    public boolean isActive() {
        return this == RUNNING || this == APPLYING;
    }
}
