package ru.fisher.ToolsMarket.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import ru.fisher.ToolsMarket.dto.AvailabilityRow;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Читает столбец A листа с заголовком «Номенклатура» до строки «Итого»
 * и столбец с заголовком «Артикул».
 */
@Service
@Slf4j
public class AvailabilityExcelParser {

    public List<AvailabilityRow> parse(InputStream inputStream) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(inputStream)) {
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();

            for (int sheetIndex = 0; sheetIndex < workbook.getNumberOfSheets(); sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                int headerRow = findHeaderRow(sheet, formatter, evaluator);
                if (headerRow < 0) {
                    continue;
                }

                int articleColumn = findArticleColumn(sheet.getRow(headerRow), formatter, evaluator);
                List<AvailabilityRow> rows = readRows(
                        sheet, headerRow, articleColumn, formatter, evaluator);
                log.info("Лист '{}': найдено строк номенклатуры: {}", sheet.getSheetName(), rows.size());
                return rows;
            }

            throw new AvailabilityImportException(
                    "В столбце A не найден заголовок «Номенклатура»");
        }
    }

    private int findHeaderRow(Sheet sheet, DataFormatter formatter, FormulaEvaluator evaluator) {
        for (Row row : sheet) {
            String value = cellText(row.getCell(0), formatter, evaluator);
            if ("номенклатура".equalsIgnoreCase(value)) {
                return row.getRowNum();
            }
        }
        return -1;
    }

    private int findArticleColumn(Row header, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (header == null) {
            return -1;
        }
        for (Cell cell : header) {
            String value = cellText(cell, formatter, evaluator).toLowerCase(Locale.ROOT);
            if ("артикул".equals(value)) {
                return cell.getColumnIndex();
            }
        }
        return -1;
    }

    private List<AvailabilityRow> readRows(Sheet sheet, int headerRow, int articleColumn,
                                           DataFormatter formatter, FormulaEvaluator evaluator) {
        List<AvailabilityRow> result = new ArrayList<>();
        for (int i = headerRow + 1; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);
            if (row == null) {
                continue;
            }

            String value = cellText(row.getCell(0), formatter, evaluator);
            if (value.toLowerCase(Locale.ROOT).startsWith("итого")) {
                break;
            }
            String article = articleColumn >= 0
                    ? cellText(row.getCell(articleColumn), formatter, evaluator)
                    : "";
            if (value.isEmpty() && article.isEmpty()) {
                continue;
            }

            result.add(new AvailabilityRow(i + 1, value, article));
        }
        return result;
    }

    private String cellText(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null) {
            return "";
        }
        return formatter.formatCellValue(cell, evaluator)
                .replace('\u00A0', ' ')
                .trim();
    }
}
