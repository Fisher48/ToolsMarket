package ru.fisher.ToolsMarket.supplierimport;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportItemRepository;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportJobRepository;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/** Фоновый поток подменён: ImportExecutor ничего не запускает, шаги вызываются из теста. */
@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class SupplierImportServiceTest {

    @Autowired
    private SupplierImportService service;
    @Autowired
    private ImportJobRepository jobs;
    @Autowired
    private ImportItemRepository items;
    @Autowired
    private ProductRepository products;

    @MockitoBean
    private ImportExecutor executor;

    private static byte[] workbook(String... rows) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("Лист1");
            for (int i = 0; i < rows.length; i++) {
                sheet.createRow(i * 2).createCell(0).setCellValue(rows[i]);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private ImportJob create(String... rows) throws IOException {
        return service.createJob("list.xlsx", new ByteArrayInputStream(workbook(rows)), null);
    }

    private ImportJob createWithSku(String... rows) throws IOException {
        return service.createJob("list.xlsx", new ByteArrayInputStream(workbookWithSku(rows)), null);
    }

    private static byte[] workbookWithSku(String... rows) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("Лист1");
            for (int i = 0; i < rows.length; i++) {
                String[] cells = rows[i].split("\\|", 2);
                var row = sheet.createRow(i * 2);
                row.createCell(0).setCellValue(cells[0]);
                if (cells.length > 1) {
                    row.createCell(1).setCellValue(cells[1]);
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void createJobClassifiesRowsAndCountsSkippedAsProcessed() throws IOException {
        ImportJob job = create(
                "1010-02-FR0600 Молоток 600г. Sturm!",
                "Щетка угольная ВАРЯГ ДЭУ 950",
                "Верстак универсальный Stavr ST 1000",
                "1010-02-fr0600 молоток 600г. sturm!");

        assertThat(job.getTotal()).isEqualTo(3);
        assertThat(job.getProcessed()).isEqualTo(1);
        assertThat(job.getStatus()).isEqualTo(ImportJobStatus.RUNNING);
        assertThat(items.findByJobIdAndStatusOrderByRowNumAsc(job.getId(), ImportItemStatus.PENDING))
                .extracting(ImportItem::getRoute).containsExactly(Route.STURM, Route.STAVR);
        List<ImportItem> skipped = items.findByJobIdAndStatusOrderByRowNumAsc(job.getId(), ImportItemStatus.SKIPPED);
        assertThat(skipped).hasSize(1);
        assertThat(skipped.get(0).getMessage()).contains("стоп-слову");
    }

    @Test
    void createJobStoresColumnBAndMarksRepeatedValueAsModel() throws IOException {
        ImportJob job = createWithSku(
                "Коронка C30TBF 30 мм|C30TBF",
                "Коронка C30TBF 40 мм|C30TBF",
                "Молоток Sturm!|1010-02-FR0600");

        List<ImportItem> pending = items.findByJobIdAndStatusOrderByRowNumAsc(job.getId(), ImportItemStatus.PENDING);

        assertThat(pending).hasSize(3);
        assertThat(pending.get(0).getSourceSku()).isEqualTo("C30TBF");
        assertThat(pending.get(0).isSourceSkuIsModel()).isTrue();
        assertThat(pending.get(1).isSourceSkuIsModel()).isTrue();
        assertThat(pending.get(2).getSourceSku()).isEqualTo("1010-02-FR0600");
        assertThat(pending.get(2).isSourceSkuIsModel()).isFalse();
    }

    @Test
    void createRowsJobMakesPendingItemsAndKeepsSourceSku() {
        ImportJob job = service.createRowsJob("stock.xlsx", List.of(
                new SupplierImportService.SourceRow(42, "Щетка угольная ВАРЯГ ДЭУ 950", "ART-42"),
                new SupplierImportService.SourceRow(43, "Саморез кровельный 4,8х19", "")), null);

        assertThat(job.getFileName()).isEqualTo("Наличие: stock.xlsx");
        assertThat(job.getStatus()).isEqualTo(ImportJobStatus.RUNNING);
        assertThat(job.getTotal()).isEqualTo(2);
        assertThat(job.getProcessed()).isZero();
        assertThat(job.getCreatedByUserId()).isNull();

        List<ImportItem> pending = items.findByJobIdAndStatusOrderByRowNumAsc(
                job.getId(), ImportItemStatus.PENDING);
        assertThat(pending).hasSize(2);
        ImportItem first = pending.get(0);
        assertThat(first.getRowNum()).isEqualTo(42);
        assertThat(first.getRawText()).isEqualTo("Щетка угольная ВАРЯГ ДЭУ 950");
        assertThat(first.getSourceSku()).isEqualTo("ART-42");
        assertThat(first.getRoute()).isEqualTo(Route.HOZTORG);
        assertThat(pending.get(1).getRowNum()).isEqualTo(43);
        assertThat(pending.get(1).getSourceSku()).isNull();
        assertThat(service.statusCounts(job.getId())).isEqualTo(Map.of(ImportItemStatus.PENDING, 2L));
    }

    @Test
    void createRowsJobRefusesEmptySelectionAndBlankText() {
        assertThatThrownBy(() -> service.createRowsJob("stock.xlsx", List.of(), null))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("Выберите хотя бы одну строку");
        assertThatThrownBy(() -> service.createRowsJob("stock.xlsx",
                List.of(new SupplierImportService.SourceRow(1, " ", "ART-1")), null))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("нет названия");
    }

    @Test
    void jobWithOnlySkippedRowsIsReadyImmediately() throws IOException {
        ImportJob job = create("Щетка угольная ВАРЯГ ДЭУ 950", "Саморез кровельный 4,8х19");

        assertThat(job.getStatus()).isEqualTo(ImportJobStatus.READY);
        assertThat(job.getFinishedAt()).isNotNull();
    }

    @Test
    void emptyOrBrokenFileIsRefused() {
        assertThatThrownBy(() -> service.createJob("x.xlsx", new ByteArrayInputStream(new byte[]{1, 2, 3}), null))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("Не удалось прочитать");
        assertThatThrownBy(() -> service.createJob("x.xlsx", new ByteArrayInputStream(workbook()), null))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("нет данных");
    }

    @Test
    void startSubmitsOnlyRunningJobs() throws IOException {
        ImportJob running = create("1010-02-FR0600 Молоток Sturm!");
        ImportJob ready = create("Щетка угольная");

        service.start(ready.getId());
        org.mockito.Mockito.verifyNoInteractions(executor);
        service.start(running.getId());

        verify(executor).submit(any(Runnable.class));
    }

    @Test
    void pauseAndResumeMoveBetweenStates() throws IOException {
        ImportJob job = create("1010-02-FR0600 Молоток Sturm!");

        assertThat(service.pause(job.getId())).isTrue();
        assertThat(jobs.statusOf(job.getId())).isEqualTo(ImportJobStatus.PAUSED);
        assertThat(service.pause(job.getId())).isFalse();
        assertThat(service.resume(job.getId())).isTrue();
        assertThat(jobs.statusOf(job.getId())).isEqualTo(ImportJobStatus.RUNNING);
        assertThat(service.resume(job.getId())).isFalse();
    }

    @Test
    void retryErrorsRequeuesErroredItemsAndRestoresProgress() throws IOException {
        ImportJob job = create("1010-02-FR0600 Молоток Sturm!", "1010-02-FR0800 Молоток Sturm!");
        service.pause(job.getId());
        List<ImportItem> pending = items.findByJobIdAndStatusOrderByRowNumAsc(job.getId(), ImportItemStatus.PENDING);
        pending.get(0).setStatus(ImportItemStatus.ERROR);
        pending.get(0).setMessage("timeout");
        items.save(pending.get(0));
        jobs.addProcessed(job.getId(), 1);

        int reset = service.retryErrors(job.getId());

        assertThat(reset).isEqualTo(1);
        assertThat(jobs.findById(job.getId()).orElseThrow().getProcessed()).isZero();
        assertThat(jobs.statusOf(job.getId())).isEqualTo(ImportJobStatus.RUNNING);
        assertThat(items.findById(pending.get(0).getId()).orElseThrow().getStatus()).isEqualTo(ImportItemStatus.PENDING);
    }

    @Test
    void retryIsRefusedWhileJobIsRunning() throws IOException {
        ImportJob job = create("1010-02-FR0600 Молоток Sturm!");

        assertThatThrownBy(() -> service.retryErrors(job.getId())).isInstanceOf(ImportValidationException.class);
    }

    @Test
    void applyIsRefusedBeforeProcessingIsFinished() throws IOException {
        ImportJob job = create("1010-02-FR0600 Молоток Sturm!");

        assertThatThrownBy(() -> service.startApply(job.getId(), 1L)).isInstanceOf(ImportValidationException.class);
    }

    @Test
    void applyWritesApplicableItemsAndFinishesJob() throws IOException {
        ImportJob job = create("Щетка угольная");
        assertThat(job.getStatus()).isEqualTo(ImportJobStatus.READY);

        ImportItem fresh = new ImportItem();
        fresh.setJobId(job.getId());
        fresh.setRowNum(10);
        fresh.setRawText("IMPORTTEST-S1 Новый товар");
        fresh.setStatus(ImportItemStatus.FOUND);
        fresh.setDecision(ImportDecision.NEW);
        fresh.setSku("IMPORTTEST-S1");
        fresh.setName("Новый товар сервиса");
        fresh.setFinalPrice(new BigDecimal("10.00"));
        fresh.setProposedPrice(new BigDecimal("10.00"));
        items.save(fresh);
        ImportItem waiting = new ImportItem();
        waiting.setJobId(job.getId());
        waiting.setRowNum(11);
        waiting.setRawText("IMPORTTEST-S2 Ждёт согласования");
        waiting.setStatus(ImportItemStatus.FOUND);
        waiting.setDecision(ImportDecision.NEW_NEEDS_APPROVAL);
        waiting.setSku("IMPORTTEST-S2");
        waiting.setName("Ждёт согласования");
        waiting.setFinalPrice(new BigDecimal("20.00"));
        items.save(waiting);

        service.startApply(job.getId(), 5L);
        assertThat(jobs.statusOf(job.getId())).isEqualTo(ImportJobStatus.APPLYING);
        service.runApply(job.getId(), 5L);

        assertThat(jobs.statusOf(job.getId())).isEqualTo(ImportJobStatus.APPLIED);
        assertThat(products.existsBySku("IMPORTTEST-S1")).isTrue();
        assertThat(products.existsBySku("IMPORTTEST-S2")).isFalse();
        assertThat(items.findById(fresh.getId()).orElseThrow().getAppliedAt()).isNotNull();
        assertThat(items.findById(waiting.getId()).orElseThrow().getAppliedAt()).isNull();

        // Второй запуск не дублирует уже применённое.
        service.startApply(job.getId(), 5L);
        service.runApply(job.getId(), 5L);
        Product created = products.findBySku("IMPORTTEST-S1").orElseThrow();
        assertThat(created.getCreatedByUserId()).isEqualTo(5L);
    }

    @Test
    void runApplyRetriesApplyErrorsButLeavesSearchErrors() throws IOException {
        ImportJob job = create("Щетка угольная");

        ImportItem applyError = new ImportItem();
        applyError.setJobId(job.getId());
        applyError.setRowNum(12);
        applyError.setRawText("IMPORTTEST-S3 Новый товар после ошибки");
        applyError.setStatus(ImportItemStatus.ERROR);
        applyError.setMessage("Не применено: duplicate key uk_attribute_category_name");
        applyError.setDecision(ImportDecision.NEW);
        applyError.setSku("IMPORTTEST-S3");
        applyError.setName("Новый товар после ошибки");
        applyError.setFinalPrice(new BigDecimal("10.00"));
        applyError.setProposedPrice(new BigDecimal("10.00"));
        items.save(applyError);

        ImportItem searchError = new ImportItem();
        searchError.setJobId(job.getId());
        searchError.setRowNum(13);
        searchError.setRawText("IMPORTTEST-S4 Ошибка поиска");
        searchError.setStatus(ImportItemStatus.ERROR);
        searchError.setMessage("HTTP 403");
        searchError.setDecision(ImportDecision.NEW);
        searchError.setSku("IMPORTTEST-S4");
        searchError.setName("Ошибка поиска");
        items.save(searchError);

        service.startApply(job.getId(), 5L);
        service.runApply(job.getId(), 5L);

        assertThat(products.existsBySku("IMPORTTEST-S3")).isTrue();
        ImportItem retried = items.findById(applyError.getId()).orElseThrow();
        assertThat(retried.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(retried.getMessage()).isNull();
        assertThat(retried.getAppliedAt()).isNotNull();

        ImportItem untouched = items.findById(searchError.getId()).orElseThrow();
        assertThat(untouched.getStatus()).isEqualTo(ImportItemStatus.ERROR);
        assertThat(untouched.getMessage()).isEqualTo("HTTP 403");
        assertThat(products.existsBySku("IMPORTTEST-S4")).isFalse();
    }

    @Test
    void interruptedJobsAreRecoveredOnStartup() throws IOException {
        ImportJob running = create("1010-02-FR0600 Молоток Sturm!");
        ImportJob applying = create("Щетка угольная");
        jobs.transition(applying.getId(), List.of(ImportJobStatus.READY), ImportJobStatus.APPLYING, null, null);

        service.recoverInterrupted();

        assertThat(jobs.statusOf(running.getId())).isEqualTo(ImportJobStatus.PAUSED);
        assertThat(jobs.statusOf(applying.getId())).isEqualTo(ImportJobStatus.READY);
    }
}
