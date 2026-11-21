package ru.fisher.ToolsMarket.supplierimport.model;

public enum ImportItemStatus {
    /** Ещё не обработана воркером. */
    PENDING,
    /** Отфильтрована по стоп-слову (тип товара). */
    SKIPPED,
    /** Запчасть: первое слово — «запчастное», дальше стоп-слово. Показывается в отчёте отдельно. */
    SKIPPED_PART,
    /** Ни на «своём», ни на остальных сайтах товар не найден. */
    NOT_FOUND,
    FOUND,
    ERROR
}
