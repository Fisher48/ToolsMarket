package ru.fisher.ToolsMarket.dto;

import ru.fisher.ToolsMarket.models.ProductAvailability;

import java.time.LocalDateTime;
import java.util.List;

public record AvailabilityImportResult(
        String filename,
        boolean dryRun,
        LocalDateTime importedAt,
        int totalRows,
        int matchedProducts,
        int matchedBySku,
        int matchedByArticle,
        int matchedByAlias,
        int matchedByCode,
        int matchedByName,
        int matchedByNameBase,
        int matchedByModel,
        int manualMatches,
        int unmatchedProducts,
        int inStockUpdated,
        int onOrderUpdated,
        int alreadyInStock,
        int alreadyOnOrder,
        int alreadyOutOfStock,
        int protectedAmbiguousProducts,
        int protectedSimilarProducts,
        List<AmbiguousRow> ambiguousRows,
        List<SimilarRow> similarRows,
        List<DuplicateRow> duplicateRows,
        List<UnmatchedRow> unmatchedRows,
        List<SkippedRow> skippedRows
) {
    public record Candidate(
            Long productId,
            String name,
            String sku,
            ProductAvailability availability,
            String sourceSite,
            int scorePercent
    ) {
        public String label() {
            StringBuilder label = new StringBuilder(name == null ? "" : name);
            if (sku != null && !sku.isBlank()) {
                label.append(" [").append(sku).append(']');
            }
            if (availability != null) {
                label.append(" — ").append(availability.getDisplayName());
            }
            if (scorePercent > 0) {
                label.append(" (").append(scorePercent).append("%)");
            }
            if (sourceSite != null && !sourceSite.isBlank()) {
                label.append(" · ").append(sourceSite);
            }
            return label.toString();
        }
    }

    public record AmbiguousRow(
            int rowNumber,
            String text,
            String article,
            List<Candidate> candidates
    ) {
        public AmbiguousRow(int rowNumber, String text, List<Candidate> candidates) {
            this(rowNumber, text, "", candidates);
        }
    }

    public record SimilarRow(
            int rowNumber,
            String text,
            String article,
            List<Candidate> candidates
    ) {
        public SimilarRow(int rowNumber, String text, List<Candidate> candidates) {
            this(rowNumber, text, "", candidates);
        }
    }

    public record DuplicateRow(int rowNumber, String text, String article, Long productId) {
        public DuplicateRow(int rowNumber, String text, Long productId) {
            this(rowNumber, text, "", productId);
        }
    }

    public record UnmatchedRow(
            int rowNumber,
            String text,
            String article
    ) {
        public UnmatchedRow(int rowNumber, String text) {
            this(rowNumber, text, "");
        }
    }

    public record SkippedRow(
            int rowNumber,
            String text,
            String article,
            String reason
    ) {
    }
}
