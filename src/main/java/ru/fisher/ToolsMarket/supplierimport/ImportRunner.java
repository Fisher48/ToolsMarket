package ru.fisher.ToolsMarket.supplierimport;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTree;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTreeLoader;
import ru.fisher.ToolsMarket.supplierimport.http.BlockedSources;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItem;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJobStatus;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportItemRepository;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportJobRepository;

import java.time.Instant;
import java.util.List;

/**
 * Фоновый цикл обработки задания: берёт необработанные позиции порциями и прогоняет через {@link ItemProcessor}.
 * Состояние пишется после каждой позиции, поэтому задание переживает рестарт и продолжается с места остановки.
 * Пауза проверяется перед каждой позицией. Сайт, ответивший 403/429, пропускается до конца прогона,
 * а его позиция получает ошибку и ручную привязку — задание продолжает обрабатывать остальные строки.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImportRunner {

    private static final int BATCH_SIZE = 50;
    private static final int MAX_ERROR_LENGTH = 1000;

    private final ImportJobRepository jobs;
    private final ImportItemRepository items;
    private final ItemProcessor processor;
    private final CategoryTreeLoader treeLoader;

    public void run(Long jobId) {
        try {
            // Новые категории при обработке не создаются (только при «Применить»), поэтому снимка хватает на весь прогон.
            CategoryTree tree = treeLoader.load();
            BlockedSources blockedSources = new BlockedSources();
            while (jobs.statusOf(jobId) == ImportJobStatus.RUNNING) {
                List<ImportItem> batch = items.findByJobIdAndStatusOrderByRowNumAsc(
                        jobId, ImportItemStatus.PENDING, PageRequest.of(0, BATCH_SIZE));
                if (batch.isEmpty()) {
                    jobs.transition(jobId, List.of(ImportJobStatus.RUNNING), ImportJobStatus.READY, null, Instant.now());
                    return;
                }
                for (ImportItem item : batch) {
                    if (jobs.statusOf(jobId) != ImportJobStatus.RUNNING) {
                        return;
                    }
                    handle(jobId, item, tree, blockedSources);
                }
            }
        } catch (Exception e) {
            log.error("Сбой обработки задания {}", jobId, e);
            jobs.transition(jobId, List.of(ImportJobStatus.RUNNING, ImportJobStatus.PAUSED),
                    ImportJobStatus.FAILED, truncate(describe(e)), Instant.now());
        }
    }

    private void handle(Long jobId, ImportItem item, CategoryTree tree, BlockedSources blockedSources) {
        try {
            processor.process(item, tree, blockedSources);
        } catch (SupplierHttpException e) {
            if (e.blocked()) {
                markError(item, e, ". Укажите ссылку вручную или повторите позже");
            } else {
                markError(item, e);
            }
        } catch (Exception e) {
            log.warn("Позиция {} (строка {}) не обработана", item.getId(), item.getRowNum(), e);
            markError(item, e);
        }
        if (item.getStatus() == ImportItemStatus.PENDING) {
            item.setStatus(ImportItemStatus.ERROR);
            item.setMessage("Позиция не обработана");
        }
        items.save(item);
        jobs.addProcessed(jobId, 1);
    }

    private static void markError(ImportItem item, Exception e) {
        markError(item, e, "");
    }

    private static void markError(ImportItem item, Exception e, String suffix) {
        item.setStatus(ImportItemStatus.ERROR);
        item.setMessage(truncate(describe(e) + suffix));
    }

    private static String describe(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String truncate(String text) {
        return text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text;
    }
}
