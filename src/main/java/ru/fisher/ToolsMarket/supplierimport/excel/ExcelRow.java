package ru.fisher.ToolsMarket.supplierimport.excel;

/** Непустая ячейка колонки A: номер строки в Excel (с 1) и нормализованный текст. */
public record ExcelRow(int rowNum, String text) {
}
