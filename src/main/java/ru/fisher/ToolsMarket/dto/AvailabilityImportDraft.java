package ru.fisher.ToolsMarket.dto;

import java.io.Serializable;
import java.time.Instant;

/**
 * Черновик импорта наличия между предпросмотром и применением: исходный файл
 * лежит в HTTP-сессии (Spring Session JDBC), решения админа приходят при применении.
 */
public record AvailabilityImportDraft(
        String filename,
        byte[] content,
        Instant createdAt
) implements Serializable {
    private static final long serialVersionUID = 1L;
}
