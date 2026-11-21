package ru.fisher.ToolsMarket.supplierimport.excel;

import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Читает колонку A первого листа: непустые ячейки, нормализация пробелов, дедуп.
 * Остальные колонки и листы игнорируются: в списке поставщика данные лежат только в A.
 */
@Component
public class ExcelListReader {

    /** Длина колонки import_item.raw_text. */
    static final int MAX_TEXT_LENGTH = 1024;

    private final DataFormatter formatter = new DataFormatter();

    public List<ExcelRow> read(InputStream in) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            List<ExcelRow> rows = new ArrayList<>();
            Set<String> seen = new HashSet<>();

            for (Row row : sheet) {
                Cell cell = row.getCell(0);
                if (cell == null) {
                    continue;
                }
                String text = normalize(formatter.formatCellValue(cell));
                if (text.isEmpty()) {
                    continue;
                }
                // Первая встреча побеждает: хранится номер строки, где позиция появилась впервые.
                if (seen.add(text.toLowerCase(Locale.ROOT))) {
                    rows.add(new ExcelRow(row.getRowNum() + 1, text));
                }
            }
            return rows;
        }
    }

    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        return text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text;
    }
}
