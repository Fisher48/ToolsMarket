package ru.fisher.ToolsMarket.service;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.dto.AvailabilityRow;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AvailabilityExcelParserTest {

    private final AvailabilityExcelParser parser = new AvailabilityExcelParser();

    @Test
    void parsesRowsAfterHeaderInColumnAAndStopsAtTotal() throws Exception {
        ByteArrayInputStream excel = createWorkbook(false);

        List<AvailabilityRow> rows = parser.parse(excel);

        assertThat(rows).containsExactly(
                new AvailabilityRow(7, "SKU-1  Дрель"),
                new AvailabilityRow(9, "SKU-2 Пила")
        );
    }

    @Test
    void throwsWhenHeaderIsMissing() throws Exception {
        assertThatThrownBy(() -> parser.parse(createWorkbook(true)))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("Номенклатура");
    }

    @Test
    void readsArticleColumnByHeaderAndPreservesLeadingZeros() throws Exception {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Лист_1");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Номенклатура");
            header.createCell(1).setCellValue("Артикул");
            Row first = sheet.createRow(1);
            first.createCell(0).setCellValue("Дрель аккумуляторная");
            first.createCell(1).setCellValue("000123");
            Row second = sheet.createRow(2);
            second.createCell(0).setCellValue("Пила");
            second.createCell(1).setCellValue("ABC-1");
            Row total = sheet.createRow(3);
            total.createCell(0).setCellValue("Итого");
            total.createCell(1).setCellValue("2");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);

            List<AvailabilityRow> rows = parser.parse(new ByteArrayInputStream(out.toByteArray()));

            assertThat(rows).containsExactly(
                    new AvailabilityRow(2, "Дрель аккумуляторная", "000123"),
                    new AvailabilityRow(3, "Пила", "ABC-1"));
        }
    }

    @Test
    void readsRowWithOnlyArticle() throws Exception {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Лист_1");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Номенклатура");
            header.createCell(1).setCellValue("Артикул");
            Row productOnlyArticle = sheet.createRow(1);
            productOnlyArticle.createCell(1).setCellValue("SKU-ONLY");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);

            List<AvailabilityRow> rows = parser.parse(new ByteArrayInputStream(out.toByteArray()));

            assertThat(rows).containsExactly(new AvailabilityRow(2, "", "SKU-ONLY"));
        }
    }

    private ByteArrayInputStream createWorkbook(boolean withoutHeader) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Лист_1");
            sheet.createRow(0).createCell(0).setCellValue("Остатки на складе");
            sheet.createRow(4).createCell(0).setCellValue(withoutHeader ? "Другое" : "Номенклатура");
            sheet.createRow(6).createCell(0).setCellValue(" SKU-1  Дрель ");
            sheet.createRow(8).createCell(0).setCellValue("SKU-2 Пила");
            Row total = sheet.createRow(10);
            total.createCell(0).setCellValue("Итого:");
            total.createCell(1).setCellValue("2");
            sheet.createRow(11).createCell(0).setCellValue("После итого не читается");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return new ByteArrayInputStream(out.toByteArray());
        }
    }
}
