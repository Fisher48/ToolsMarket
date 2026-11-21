package ru.fisher.ToolsMarket.supplierimport;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Отдельный однопоточный исполнитель импорта: обработка списка и применение черновика идут по одному,
 * общий {@code taskExecutor} приложения не занимается. Это обёртка, а не бин {@code Executor},
 * чтобы не влиять на выбор исполнителя в {@code @Async} и Spring MVC.
 */
@Component
public class ImportExecutor {

    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "supplier-import");
        thread.setDaemon(true);
        return thread;
    });

    public void submit(Runnable task) {
        executor.submit(task);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
