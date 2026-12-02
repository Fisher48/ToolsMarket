package ru.fisher.ToolsMarket.supplierimport;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.supplierimport.excel.ExcelListReader;
import ru.fisher.ToolsMarket.supplierimport.excel.ExcelRow;
import ru.fisher.ToolsMarket.supplierimport.excel.RowCandidate;
import ru.fisher.ToolsMarket.supplierimport.excel.RowClassifier;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItem;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJob;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJobStatus;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportItemRepository;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportJobRepository;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Жизненный цикл задания импорта: создание, пауза, продолжение, повтор ошибок, применение. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierImportService {

    private static final int MAX_ERROR_LENGTH = 1000;
    private static final String APPLY_ERROR_PREFIX = "Не применено:";

    private final ExcelListReader reader;
    private final RowClassifier classifier;
    private final ImportJobRepository jobs;
    private final ImportItemRepository items;
    private final ImportRunner runner;
    private final ItemApplier applier;
    private final ImportExecutor executor;

    public List<ImportJob> recentJobs() {
        return jobs.findTop20ByOrderByIdDesc();
    }

    public Optional<ImportJob> findJob(Long id) {
        return jobs.findById(id);
    }

    /**
     * Читает файл, классифицирует строки и сохраняет черновик. Фоновую обработку запускает {@link #start}
     * после коммита: воркер должен видеть уже сохранённые позиции.
     */
    @Transactional
    public ImportJob createJob(String fileName, InputStream in, Long userId) {
        List<ExcelRow> rows;
        try {
            rows = reader.read(in);
        } catch (Exception e) {
            throw new ImportValidationException("Не удалось прочитать файл: " + e.getMessage());
        }
        if (rows.isEmpty()) {
            throw new ImportValidationException("В первой колонке файла нет данных");
        }

        ImportJob job = new ImportJob();
        job.setFileName(fileName == null || fileName.isBlank() ? "import.xlsx"
                : fileName.length() > 255 ? fileName.substring(0, 255) : fileName);
        job.setCreatedByUserId(userId);
        job.setStatus(ImportJobStatus.RUNNING);
        job.setTotal(rows.size());
        job = jobs.save(job);

        List<ImportItem> toSave = new ArrayList<>(rows.size());
        int pending = 0;
        for (ExcelRow row : rows) {
            RowCandidate candidate = classifier.classify(row);
            ImportItem item = new ImportItem();
            item.setJobId(job.getId());
            item.setRowNum(row.rowNum());
            item.setRawText(row.text());
            item.setSourceSku(candidate.sourceSku());
            item.setSourceSkuIsModel(candidate.sourceSkuIsModel());
            item.setRoute(candidate.route());
            item.setStatus(candidate.status());
            if (candidate.skipped()) {
                item.setMessage(candidate.status() == ImportItemStatus.SKIPPED_PART
                        ? "Запчасть: пропущено по стоп-слову"
                        : "Пропущено по стоп-слову");
            } else {
                pending++;
            }
            toSave.add(item);
        }
        items.saveAll(toSave);

        job.setProcessed(rows.size() - pending);
        if (pending == 0) {
            job.setStatus(ImportJobStatus.READY);
            job.setFinishedAt(Instant.now());
        }
        return jobs.save(job);
    }

    /** Запускает фоновую обработку, если задание ждёт её. */
    public void start(Long jobId) {
        if (jobs.statusOf(jobId) == ImportJobStatus.RUNNING) {
            executor.submit(() -> runner.run(jobId));
        }
    }

    public boolean pause(Long jobId) {
        return jobs.transition(jobId, List.of(ImportJobStatus.RUNNING), ImportJobStatus.PAUSED, null, null) > 0;
    }

    public boolean resume(Long jobId) {
        boolean changed = jobs.transition(jobId, List.of(ImportJobStatus.PAUSED, ImportJobStatus.FAILED),
                ImportJobStatus.RUNNING, null, null) > 0;
        if (changed) {
            start(jobId);
        }
        return changed;
    }

    /** Возвращает позиции с ошибкой в очередь. @return сколько позиций поставлено на повтор */
    @Transactional
    public int retryErrors(Long jobId) {
        ImportJobStatus status = jobs.statusOf(jobId);
        if (status == null || status.isActive()) {
            throw new ImportValidationException("Дождитесь окончания текущей операции");
        }
        int reset = items.resetErrors(jobId, ImportItemStatus.PENDING, ImportItemStatus.ERROR);
        if (reset == 0) {
            return 0;
        }
        jobs.addProcessed(jobId, -reset);
        jobs.transition(jobId, List.of(ImportJobStatus.READY, ImportJobStatus.PAUSED,
                ImportJobStatus.APPLIED, ImportJobStatus.FAILED), ImportJobStatus.RUNNING, null, null);
        return reset;
    }

    /** После retryErrors запуск воркера делает контроллер, когда транзакция уже закоммитилась. */
    public void startAfterRetry(Long jobId) {
        start(jobId);
    }

    public void startApply(Long jobId, Long userId) {
        boolean started = jobs.transition(jobId, List.of(ImportJobStatus.READY, ImportJobStatus.APPLIED),
                ImportJobStatus.APPLYING, null, null) > 0;
        if (!started) {
            throw new ImportValidationException("Применить можно только после окончания обработки");
        }
        executor.submit(() -> runApply(jobId, userId));
    }

    /** Применяет утверждённые позиции. Публичный, чтобы тесты могли вызвать его синхронно. */
    public void runApply(Long jobId, Long userId) {
        try {
            ItemApplier.Context context = new ItemApplier.Context();
            for (ImportItem item : items.findForApply(jobId, ImportItemStatus.FOUND, ImportItemStatus.ERROR,
                    APPLY_ERROR_PREFIX + "%")) {
                String previousApplyError = item.getStatus() == ImportItemStatus.ERROR ? item.getMessage() : null;
                if (previousApplyError != null) {
                    item.setStatus(ImportItemStatus.FOUND);
                    item.setMessage(null);
                }
                if (ItemApplier.isApplicable(item)) {
                    applier.apply(item, userId, context);
                    items.save(item);
                } else if (previousApplyError != null) {
                    item.setStatus(ImportItemStatus.ERROR);
                    item.setMessage(previousApplyError);
                    items.save(item);
                }
            }
            jobs.transition(jobId, List.of(ImportJobStatus.APPLYING), ImportJobStatus.APPLIED, null, Instant.now());
        } catch (Exception e) {
            log.error("Сбой применения задания {}", jobId, e);
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            jobs.transition(jobId, List.of(ImportJobStatus.APPLYING), ImportJobStatus.READY,
                    message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message, null);
        }
    }

    /**
     * Потоки обработки не переживают рестарт (деплой останавливает весь стек): задания, которые были в работе,
     * ставим на паузу, а применявшиеся возвращаем в «готово». Применённые позиции помечены appliedAt и не повторятся.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        int paused = jobs.transitionAll(ImportJobStatus.RUNNING, ImportJobStatus.PAUSED);
        int ready = jobs.transitionAll(ImportJobStatus.APPLYING, ImportJobStatus.READY);
        if (paused + ready > 0) {
            log.warn("Прерванные задания импорта: на паузу {}, возвращено в «готово» {}", paused, ready);
        }
    }
}
