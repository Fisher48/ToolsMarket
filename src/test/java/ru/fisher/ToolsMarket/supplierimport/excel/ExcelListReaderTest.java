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
    void readsColumnsAAndBAndKeepsExcelRowNumbers() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "1010-02-FR0600 Молоток", "1010-02-FR0600");
            sheet.createRow(1);                              // пустая строка между данными
            put(sheet, 2, "Дрель Sturm!", "D-1");
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows).containsExactly(
                new ExcelRow(1, "1010-02-FR0600 Молоток", "1010-02-FR0600", false),
                new ExcelRow(3, "Дрель Sturm!", "D-1", false));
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
                new ExcelRow(1, "Молоток слесарный", null, false),
                new ExcelRow(5, "Молоток кувалда", null, false));
    }

    @Test
    void marksRepeatedColumnBAsModel() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "Коронка C30TBF 30 мм", "C30TBF");
            put(sheet, 1, "Коронка C30TBF 40 мм", "C30TBF");
            put(sheet, 2, "Молоток Sturm!", "1010-02-FR0600");
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows.get(0).sourceSku()).isEqualTo("C30TBF");
        assertThat(rows.get(0).sourceSkuIsModel()).isTrue();
        assertThat(rows.get(1).sourceSkuIsModel()).isTrue();
        assertThat(rows.get(2).sourceSku()).isEqualTo("1010-02-FR0600");
        assertThat(rows.get(2).sourceSkuIsModel()).isFalse();
    }

    @Test
    void normalizesColumnB() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "Позиция 1", " Артикул: 1041-05-12 rus ");
            put(sheet, 1, "Позиция 2", "C30 TBF");
            put(sheet, 2, "Позиция 3", "Артикул");
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows).extracting(ExcelRow::sourceSku)
                .containsExactly("1041-05-12", "C30 TBF", null);
    }

    @Test
    void repeatedBrandedColumnBIsStillModel() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "Пила цепная HSPTC 1", "HSPTC STURM");
            put(sheet, 1, "Пила цепная HSPTC 2", "HSPTC");
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows.get(0).sourceSku()).isEqualTo("HSPTC STURM");
        assertThat(rows.get(0).sourceSkuIsModel()).isTrue();
        assertThat(rows.get(1).sourceSkuIsModel()).isTrue();
    }

    @Test
    void dropsExcelErrorsInColumnB() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "Позиция 1", "#NULL!");
            put(sheet, 1, "Позиция 2", "#N/A");
            put(sheet, 2, "Позиция 3", "#REF!");
            put(sheet, 3, "Позиция 4", "#DIV/0!");
            put(sheet, 4, "Позиция 5", "HK1045-01-1/2");
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows).extracting(ExcelRow::sourceSku)
                .containsExactly(null, null, null, null, "HK1045-01-1/2");
    }

    @Test
    void skipsHeaderButKeepsShortNumericRow() throws IOException {
        byte[] file = workbook(sheet -> {
            put(sheet, 0, "Номенклатура", "Артикул");
            put(sheet, 1, "41");
        });

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows).containsExactly(new ExcelRow(2, "41", null, false));
    }

    @Test
    void truncatesTextToColumnLength() throws IOException {
        byte[] file = workbook(sheet -> put(sheet, 0, "x".repeat(2000)));

        List<ExcelRow> rows = reader.read(new ByteArrayInputStream(file));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).text()).hasSize(ExcelListReader.MAX_TEXT_LENGTH);
    }

    private static void put(Sheet sheet, int rowIndex, String value) {
        put(sheet, rowIndex, value, null);
    }

    private static void put(Sheet sheet, int rowIndex, String value, String sourceSku) {
        Row row = sheet.getRow(rowIndex) != null ? sheet.getRow(rowIndex) : sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(value);
        if (sourceSku != null) {
            row.createCell(1).setCellValue(sourceSku);
        }
    }

    private static byte[] workbook(java.util.function.Consumer<Sheet> fill) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            fill.accept(wb.createSheet("Лист1"));
            wb.write(out);
            return out.toByteArray();
        }
    }
}
