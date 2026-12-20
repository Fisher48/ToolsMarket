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
