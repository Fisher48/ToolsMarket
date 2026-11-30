package ru.fisher.ToolsMarket.supplierimport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTree;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTreeLoader;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItem;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJobStatus;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportItemRepository;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportJobRepository;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImportRunnerTest {

    private static final Long JOB = 3L;

    private ImportJobRepository jobs;
    private ImportItemRepository items;
    private ItemProcessor processor;
    private ImportRunner runner;

    private static ImportItem pending(int row) {
        ImportItem item = new ImportItem();
        item.setId((long) row);
        item.setJobId(JOB);
        item.setRowNum(row);
        item.setRawText("Позиция " + row);
        item.setStatus(ImportItemStatus.PENDING);
        return item;
    }

    @BeforeEach
    void setUp() {
        jobs = mock(ImportJobRepository.class);
        items = mock(ImportItemRepository.class);
        processor = mock(ItemProcessor.class);
        CategoryTreeLoader loader = mock(CategoryTreeLoader.class);
        when(loader.load()).thenReturn(new CategoryTree(List.of()));
        runner = new ImportRunner(jobs, items, processor, loader);
        when(jobs.statusOf(JOB)).thenReturn(ImportJobStatus.RUNNING);
    }

    private void doneStatusAfterProcessing(ImportItem... processed) throws IOException {
        for (ImportItem item : processed) {
            doAnswer(inv -> {
                item.setStatus(ImportItemStatus.FOUND);
                return null;
            }).when(processor).process(eq(item), any(), any());
        }
    }

    @Test
    void processesBatchesUntilQueueIsEmptyThenMarksJobReady() throws IOException {
        ImportItem first = pending(1);
        ImportItem second = pending(2);
        doneStatusAfterProcessing(first, second);
        when(items.findByJobIdAndStatusOrderByRowNumAsc(eq(JOB), eq(ImportItemStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(first, second))
                .thenReturn(List.of());

        runner.run(JOB);

        verify(items, times(2)).save(any(ImportItem.class));
        verify(jobs, times(2)).addProcessed(JOB, 1);
        verify(jobs).transition(eq(JOB), eq(List.of(ImportJobStatus.RUNNING)), eq(ImportJobStatus.READY), isNull(), any(Instant.class));
    }

    @Test
    void failedItemGetsErrorAndProcessingContinues() throws IOException {
        ImportItem broken = pending(1);
        ImportItem fine = pending(2);
        doThrow(new IOException("timeout")).when(processor).process(eq(broken), any(), any());
        doneStatusAfterProcessing(fine);
        when(items.findByJobIdAndStatusOrderByRowNumAsc(eq(JOB), eq(ImportItemStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(broken, fine))
                .thenReturn(List.of());

        runner.run(JOB);

        assertThat(broken.getStatus()).isEqualTo(ImportItemStatus.ERROR);
        assertThat(broken.getMessage()).contains("timeout");
        assertThat(fine.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        verify(jobs, times(2)).addProcessed(JOB, 1);
    }

    @Test
    void blockedSiteMarksErrorAndProcessingContinues() throws IOException {
        ImportItem blocked = pending(1);
        ImportItem fine = pending(2);
        doThrow(new SupplierHttpException(403, true, "Сайт fdbrait.ru заблокировал запрос (HTTP 403)"))
                .when(processor).process(eq(blocked), any(), any());
        doneStatusAfterProcessing(fine);
        when(items.findByJobIdAndStatusOrderByRowNumAsc(eq(JOB), eq(ImportItemStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(blocked, fine))
                .thenReturn(List.of());

        runner.run(JOB);

        assertThat(blocked.getStatus()).isEqualTo(ImportItemStatus.ERROR);
        assertThat(blocked.getMessage()).contains("заблокировал", "Укажите ссылку вручную");
        assertThat(fine.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        verify(items, times(2)).save(any(ImportItem.class));
        verify(jobs, times(2)).addProcessed(JOB, 1);
        verify(jobs, never()).transition(any(), any(), eq(ImportJobStatus.PAUSED), any(), any());
        verify(processor).process(eq(fine), any(), any());
    }

    @Test
    void stopsWhenJobIsPausedBetweenItems() throws IOException {
        ImportItem first = pending(1);
        ImportItem second = pending(2);
        doneStatusAfterProcessing(first);
        when(items.findByJobIdAndStatusOrderByRowNumAsc(eq(JOB), eq(ImportItemStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(jobs.statusOf(JOB)).thenReturn(ImportJobStatus.RUNNING, ImportJobStatus.RUNNING, ImportJobStatus.PAUSED);

        runner.run(JOB);

        verify(processor).process(eq(first), any(), any());
        verify(processor, never()).process(eq(second), any(), any());
        verify(jobs, never()).transition(any(), any(), eq(ImportJobStatus.READY), any(), any());
    }

    @Test
    void doesNothingWhenJobIsNotRunning() {
        when(jobs.statusOf(JOB)).thenReturn(ImportJobStatus.PAUSED);

        runner.run(JOB);

        verifyNoInteractions(items, processor);
    }

    @Test
    void itemLeftPendingByProcessorBecomesError() throws IOException {
        ImportItem stuck = pending(1);
        when(items.findByJobIdAndStatusOrderByRowNumAsc(eq(JOB), eq(ImportItemStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(stuck))
                .thenReturn(List.of());

        runner.run(JOB);

        assertThat(stuck.getStatus()).isEqualTo(ImportItemStatus.ERROR);
    }

    @Test
    void unexpectedFailureMarksJobFailed() {
        when(items.findByJobIdAndStatusOrderByRowNumAsc(eq(JOB), eq(ImportItemStatus.PENDING), any(Pageable.class)))
                .thenThrow(new IllegalStateException("БД недоступна"));

        runner.run(JOB);

        verify(jobs).transition(eq(JOB), any(), eq(ImportJobStatus.FAILED), contains("БД недоступна"), any(Instant.class));
    }
}
