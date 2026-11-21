package ru.fisher.ToolsMarket.supplierimport;

import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.ImportDecision;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItem;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportItemRepository;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Выгрузка позиций, для которых цену нужно проверить вручную: с готовыми ссылками на поиск
 * (vseinstrumenti.ru автоматически не опрашивается: закрыт капчей).
 */
@Component
@RequiredArgsConstructor
public class ManualExport {

    private static final String[] HEADERS = {
            "Строка", "Наименование", "Артикул", "Цена у нас", "Причина", "Поиск: vseinstrumenti", "Поиск: Яндекс", "Цена (вручную)"};
    private static final int[] WIDTHS = {8, 70, 20, 14, 50, 45, 45, 16};

    private final ImportItemRepository items;

    public byte[] build(Long jobId) throws IOException {
        List<ImportItem> rows = new ArrayList<>(items.findByJobIdAndDecisionOrderByRowNumAsc(jobId, ImportDecision.MANUAL_PRICE));
        rows.addAll(items.findByJobIdAndStatusOrderByRowNumAsc(jobId, ImportItemStatus.NOT_FOUND));
        rows.sort(Comparator.comparingInt(ImportItem::getRowNum));

        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Нужна цена");
            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle header = workbook.createCellStyle();
            header.setFont(bold);

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(header);
                sheet.setColumnWidth(i, WIDTHS[i] * 256);
            }
            int rowIndex = 1;
            for (ImportItem item : rows) {
                String query = ManualSearch.queryFor(item);
                Row row = sheet.createRow(rowIndex++);
                row.createCell(0).setCellValue(item.getRowNum());
                row.createCell(1).setCellValue(item.getRawText());
                row.createCell(2).setCellValue(item.getSku() == null ? "" : item.getSku());
                if (item.getCurrentPrice() != null) {
                    row.createCell(3).setCellValue(item.getCurrentPrice().doubleValue());
                }
                row.createCell(4).setCellValue(item.getMessage() == null ? "" : item.getMessage());
                row.createCell(5).setCellValue(ManualSearch.vseinstrumenti(query));
                row.createCell(6).setCellValue(ManualSearch.yandex(query));
            }
            workbook.write(out);
            return out.toByteArray();
        }
    }
}
