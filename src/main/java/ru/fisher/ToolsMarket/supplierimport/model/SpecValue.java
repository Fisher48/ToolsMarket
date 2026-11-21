package ru.fisher.ToolsMarket.supplierimport.model;

/** Нормализованная характеристика с сайта поставщика (хранится в import_item.specs). */
public record SpecValue(String name, String unit, String value) {
}
