package ru.fisher.ToolsMarket.supplierimport.excel;

import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Прогоняет настоящий AllProducts.xlsx через ExcelListReader и RowClassifier и пишет сводку в
 * target/supplier-import-stats.txt — чтобы сверить числа с планом (раздел 0). Файл лежит в корне
 * проекта и не в git, поэтому без него тест пропускается.
 */
class AllProductsStatsTest {

    private static final Path FILE = Path.of("AllProducts.xlsx");
    private static final Path REPORT = Path.of("target", "supplier-import-stats.txt");

    @Test
    void classifiesRealList() throws IOException {
        assumeTrue(Files.exists(FILE), "AllProducts.xlsx не найден в корне проекта");
        // В приложении это делает PoiConfig; в голом JUnit-тесте настраиваем сами.
        ZipSecureFile.setMinInflateRatio(0.001);

        List<ExcelRow> rows;
        try (InputStream in = Files.newInputStream(FILE)) {
            rows = new ExcelListReader().read(in);
        }
        RowClassifier classifier = new RowClassifier();
        List<RowCandidate> all = rows.stream().map(classifier::classify).toList();

        Map<Route, Integer> byRoute = new EnumMap<>(Route.class);
        Map<ImportItemStatus, Integer> byStatus = new EnumMap<>(ImportItemStatus.class);
        List<String> skipped = new ArrayList<>();
        List<String> pendingWithoutSkuAndModel = new ArrayList<>();
        for (RowCandidate c : all) {
            byStatus.merge(c.status(), 1, Integer::sum);
            if (c.skipped()) {
                skipped.add(c.status() + " | " + c.rawText());
                continue;
            }
            byRoute.merge(c.route(), 1, Integer::sum);
            if (c.skuCandidate() == null && c.modelCandidates().isEmpty()) {
                pendingWithoutSkuAndModel.add(c.route() + " | " + c.rawText());
            }
        }

        StringBuilder report = new StringBuilder();
        report.append("Уникальных позиций: ").append(all.size()).append('\n');
        report.append("По статусам: ").append(byStatus).append('\n');
        report.append("К обработке по маршрутам: ").append(byRoute).append('\n');
        report.append("К обработке без артикула и без модели: ").append(pendingWithoutSkuAndModel.size()).append("\n\n");
        report.append("=== Пропущенные ===\n").append(String.join("\n", skipped)).append("\n\n");
        report.append("=== Без артикула и модели ===\n").append(String.join("\n", pendingWithoutSkuAndModel)).append('\n');

        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report.toString());
        System.out.println("supplier-import: " + all.size() + " позиций, статусы " + byStatus
                + ", маршруты " + byRoute + ", отчёт: " + REPORT);

        assertThat(all.size()).isGreaterThan(2000);
        assertThat(byRoute.get(Route.STURM)).isGreaterThan(700);
        assertThat(byRoute.get(Route.HANSKONNER)).isGreaterThan(100);
        assertThat(byStatus.get(ImportItemStatus.SKIPPED)).isPositive();
    }
}
