package ru.fisher.ToolsMarket.dto;

import java.time.LocalDateTime;
import java.util.List;

public record AvailabilityImportResult(
        String filename,
        boolean dryRun,
        LocalDateTime importedAt,
        int totalRows,
        int matchedProducts,
        int matchedBySku,
        int matchedByName,
        int matchedByNameWithDetails,
        int unmatchedProducts,
        int inStockUpdated,
        int onOrderUpdated,
        int alreadyInStock,
        int alreadyOnOrder,
        int alreadyOutOfStock,
        int protectedAmbiguousProducts,
        List<AmbiguousRow> ambiguousRows,
        List<DuplicateRow> duplicateRows,
        List<UnmatchedRow> unmatchedRows
) {
    public record AmbiguousRow(int rowNumber, String text, List<Long> productIds) {
    }

    public record DuplicateRow(int rowNumber, String text, Long productId) {
    }

    public record UnmatchedRow(int rowNumber, String text) {
    }
}
