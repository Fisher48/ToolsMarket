package ru.fisher.ToolsMarket.supplierimport.excel;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExcelListReaderTest {

    private final ExcelListReader reader = new ExcelListReader();

    @Test
    void readsColumnAOnlyAndKeepsExcelRowNumbers() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "1010-02-FR0600 Молоток");
            sheet.createRow(1);                              // пустая строка между данными
            put(sheet, 2, "Дрель Sturm!");
            sheet.getRow(2).createCell(1).setCellValue("не нужная колонка B");
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows).containsExactly(
                new ExcelRow(1, "1010-02-FR0600 Молоток"),
                new ExcelRow(3, "Дрель Sturm!"));
    }

    @Test
    void normalizesWhitespaceAndDeduplicatesIgnoringCase() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "  Молоток   слесарный ");
            put(sheet, 2, "молоток слесарный");              // дубль без учёта регистра и пробелов
            put(sheet, 4, "Молоток\u00A0кувалда");           // неразрывный пробел
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        // Побеждает первая встреча: номер строки — где позиция появилась впервые.
        assertThat(rows).containsExactly(
                new ExcelRow(1, "Молоток слесарный"),
                new ExcelRow(5, "Молоток кувалда"));
    }

    @Test
    void truncatesTextToColumnLength() throws IOException {
        byte[] file = workbook(sheet -> put(sheet, 0, "x".repeat(2000)));

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).text()).hasSize(ExcelListReader.MAX_TEXT_LENGTH);
    }

    private static void put(Sheet sheet, int rowIndex, String value) {
        Row row = sheet.getRow(rowIndex) != null ? sheet.getRow(rowIndex) : sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(value);
    }

    private static byte[] workbook(java.util.function.Consumer<Sheet> fill) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            fill.accept(wb.createSheet("Лист1"));
            wb.write(out);
            return out.toByteArray();
        }
    }
}
