package ru.fisher.ToolsMarket.supplierimport.model;

/**
 * Сайт, на котором ищем данные о позиции из Excel-списка (определяется по бренду в названии).
 * OTHER — «своего» сайта нет, остаётся запасной поиск по остальным сайтам списка.
 */
public enum Route {
    STURM,
    HANSKONNER,
    STAVR,
    TEH,
    KRATON,
    BRAIT,
    BOHRER,
    NUMBER_ONE,
    HOZTORG,
    OTHER
}
