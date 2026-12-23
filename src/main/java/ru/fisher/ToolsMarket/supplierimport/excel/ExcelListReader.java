package ru.fisher.ToolsMarket.supplierimport.excel;

import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Читает первый лист: колонка A — название позиции, колонка B — артикул или модель с сайта.
 * Пустые строки и дубли A отбрасываются, номера строк сохраняются как в Excel.
 */
@Component
public class ExcelListReader {

    /** Длина колонки import_item.raw_text. */
    static final int MAX_TEXT_LENGTH = 1024;
    /** Длина import_item.source_sku / sku. */
    static final int MAX_SKU_LENGTH = 100;

    private static final Pattern RUS = Pattern.compile(
            "(?<![\\p{L}\\p{N}])rus(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SKU_PREFIX = Pattern.compile(
            "^(?:арт(?:икул)?\\.?\\s*[:№#-]?\\s*)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final DataFormatter formatter = new DataFormatter();

    private record ParsedRow(int rowNum, String text, String sourceSku) {
    }

    public List<ExcelRow> read(InputStream in) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            List<ParsedRow> parsed = new ArrayList<>();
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
                String sourceSku = normalizeSourceSku(cellValue(row, 1));
                if (isHeader(text, sourceSku)) {
                    continue;
                }
                // Первая встреча побеждает: номер строки — где позиция появилась впервые.
                if (seen.add(dedupKey(text))) {
                    parsed.add(new ParsedRow(row.getRowNum() + 1, text, sourceSku));
                }
            }

            Map<String, Integer> skuCounts = new HashMap<>();
            for (ParsedRow row : parsed) {
                String key = skuKey(BrandWords.strip(row.sourceSku()));
                if (key != null) {
                    skuCounts.merge(key, 1, Integer::sum);
                }
            }

            List<ExcelRow> rows = new ArrayList<>(parsed.size());
            for (ParsedRow row : parsed) {
                String key = skuKey(BrandWords.strip(row.sourceSku()));
                boolean model = key != null && skuCounts.getOrDefault(key, 0) > 1;
                rows.add(new ExcelRow(row.rowNum(), row.text(), row.sourceSku(), model));
            }
            return rows;
        }
    }

    private static boolean isHeader(String text, String sourceSku) {
        String a = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (!a.equals("номенклатура") && !a.equals("наименование") && !a.equals("товар")) {
            return false;
        }
        if (sourceSku == null) {
            return true;
        }
        String b = sourceSku.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return b.equals("артикул") || b.equals("модель") || b.equals("артикул модель");
    }

    private String cellValue(Row row, int index) {
        Cell cell = row.getCell(index);
        return cell == null ? null : formatter.formatCellValue(cell);
    }

    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        return text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text;
    }

    /** B: убираем подпись «Артикул», хвост «rus», лишние пробелы и ограничиваем длину. */
    static String normalizeSourceSku(String raw) {
        String text = normalize(raw);
        if (text.isEmpty() || ExcelErrors.isError(text)) {
            return null;
        }
        text = SKU_PREFIX.matcher(text).replaceFirst("");
        text = text.replaceFirst("(?i)\\s+rus\\s*$", "").trim();
        text = text.replaceAll("^[,;:]+|[,;:]+$", "").trim();
        if (text.isEmpty() || ExcelErrors.isError(text)) {
            return null;
        }
        return text.length() > MAX_SKU_LENGTH ? text.substring(0, MAX_SKU_LENGTH) : text;
    }

    /** Дедуп A не зависит от служебного токена «rus» и регистра. */
    static String dedupKey(String text) {
        return RUS.matcher(text).replaceAll(" ").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    /** Ключ B без регистра, пробелов и пунктуации: «C30 TBF» и «c30-tbf» — одно значение. */
    static String skuKey(String sku) {
        if (sku == null) {
            return null;
        }
        String key = sku.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        return key.isEmpty() ? null : key;
    }
}
