package ru.fisher.ToolsMarket.supplierimport.excel;

/**
 * Непустая ячейка колонки A: номер строки в Excel (с 1), нормализованный текст и значение колонки B.
 *
 * @param sourceSku        артикул/модель из B; null, если B пустая
 * @param sourceSkuIsModel true — B повторяется в файле и является моделью, а не артикулом
 */
public record ExcelRow(int rowNum, String text, String sourceSku, boolean sourceSkuIsModel) {

    public ExcelRow(int rowNum, String text) {
        this(rowNum, text, null, false);
    }
}
