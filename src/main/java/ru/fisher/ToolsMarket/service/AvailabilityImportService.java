package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.dto.AvailabilityRow;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.repository.ProductRepository;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Slf4j
@RequiredArgsConstructor
public class AvailabilityImportService {

    private final AvailabilityExcelParser excelParser;
    private final AvailabilityRowMatcher rowMatcher;
    private final AvailabilityCandidateFinder candidateFinder;
    private final ProductRepository productRepository;

    /**
     * Применяет статусы наличия по таблице остатков: сопоставленные товары получают
     * IN_STOCK, остальные отсутствующие в таблице — ON_ORDER, кроме уже ON_ORDER
     * и OUT_OF_STOCK. Цены не меняет.
     */
    @Transactional
    public AvailabilityImportResult importAvailability(InputStream is, String filename)
            throws IOException {
        return importAvailability(is, filename, Map.of());
    }

    @Transactional
    public AvailabilityImportResult importAvailability(
            InputStream is, String filename, Map<Integer, Long> decisions)
            throws IOException {
        return runImport(is, filename, decisions, false);
    }

    /**
     * Строит отчёт без изменения БД.
     */
    @Transactional(readOnly = true)
    public AvailabilityImportResult dryRunImport(InputStream is, String filename)
            throws IOException {
        return dryRunImport(is, filename, Map.of());
    }

    @Transactional(readOnly = true)
    public AvailabilityImportResult dryRunImport(
            InputStream is, String filename, Map<Integer, Long> decisions)
            throws IOException {
        return runImport(is, filename, decisions, true);
    }

    private AvailabilityImportResult runImport(
            InputStream is, String filename, Map<Integer, Long> decisions, boolean dryRun)
            throws IOException {
        long startTime = System.currentTimeMillis();
        List<AvailabilityRow> rows = parseRows(is);
        Map<Integer, Long> safeDecisions = decisions == null ? Map.of() : decisions;

        Set<Integer> rowNumbers = new HashSet<>();
        for (AvailabilityRow row : rows) {
            rowNumbers.add(row.rowNumber());
        }
        for (Integer rowNumber : safeDecisions.keySet()) {
            if (!rowNumbers.contains(rowNumber)) {
                throw new AvailabilityImportException(
                        "Решение для строки " + rowNumber + " не найдено в файле");
            }
        }

        List<Product> products = productRepository.findAll();
        AvailabilityRowMatcher.Index index = rowMatcher.buildIndex(products);
        AvailabilityCandidateFinder.Index candidateIndex = candidateFinder.buildIndex(products);

        Map<Long, AvailabilityRowMatcher.MatchMethod> matchedMethods = new LinkedHashMap<>();
        Set<Long> manualMatchedIds = new LinkedHashSet<>();
        Set<Long> protectedAmbiguousIds = new LinkedHashSet<>();
        List<AvailabilityImportResult.AmbiguousRow> ambiguousRows = new ArrayList<>();
        List<AvailabilityImportResult.SimilarRow> similarRows = new ArrayList<>();
        List<AvailabilityImportResult.DuplicateRow> duplicateRows = new ArrayList<>();
        List<AvailabilityImportResult.UnmatchedRow> unmatchedRows = new ArrayList<>();

        for (AvailabilityRow row : rows) {
            AvailabilityRowMatcher.Resolution resolution = rowMatcher.resolve(row.text(), index);
            Long decision = safeDecisions.get(row.rowNumber());

            if (resolution.isAmbiguous()) {
                List<AvailabilityImportResult.Candidate> candidates =
                        toCandidates(resolution.ambiguousCandidates(), 0);
                if (decision != null) {
                    if (candidates.stream().noneMatch(c -> c.productId().equals(decision))) {
                        throw new AvailabilityImportException(
                                "Товар #" + decision + " не среди кандидатов строки " + row.rowNumber());
                    }
                    addManualMatch(row, decision, matchedMethods, manualMatchedIds, duplicateRows);
                } else {
                    protectedAmbiguousIds.addAll(resolution.ambiguousCandidates().stream()
                            .map(Product::getId)
                            .toList());
                    ambiguousRows.add(new AvailabilityImportResult.AmbiguousRow(
                            row.rowNumber(), row.text(), candidates));
                }
                continue;
            }

            if (resolution.isMatched()) {
                Product matched = resolution.product();
                if (decision != null && !decision.equals(matched.getId())) {
                    throw new AvailabilityImportException(
                            "Решение для строки " + row.rowNumber()
                                    + " противоречит автоматическому сопоставлению");
                }
                if (matchedMethods.containsKey(matched.getId())
                        || manualMatchedIds.contains(matched.getId())) {
                    duplicateRows.add(new AvailabilityImportResult.DuplicateRow(
                            row.rowNumber(), row.text(), matched.getId()));
                } else {
                    matchedMethods.put(matched.getId(), resolution.method());
                }
                continue;
            }

            List<AvailabilityCandidateFinder.ScoredCandidate> scored =
                    candidateFinder.findSimilar(row.text(), candidateIndex);
            List<AvailabilityImportResult.Candidate> candidates = toCandidates(scored);
            if (decision != null) {
                if (candidates.stream().noneMatch(c -> c.productId().equals(decision))) {
                    throw new AvailabilityImportException(
                            "Товар #" + decision + " не среди похожих кандидатов строки "
                                    + row.rowNumber());
                }
                addManualMatch(row, decision, matchedMethods, manualMatchedIds, duplicateRows);
            } else if (!candidates.isEmpty()) {
                similarRows.add(new AvailabilityImportResult.SimilarRow(
                        row.rowNumber(), row.text(), candidates));
            } else {
                unmatchedRows.add(new AvailabilityImportResult.UnmatchedRow(
                        row.rowNumber(), row.text()));
            }
        }

        Set<Long> matchedIds = new LinkedHashSet<>(matchedMethods.keySet());
        matchedIds.addAll(manualMatchedIds);
        protectedAmbiguousIds.removeAll(matchedIds);

        if (matchedIds.isEmpty()) {
            throw new AvailabilityImportException(
                    "Ни одна строка таблицы не сопоставлена с товарами каталога — импорт отменён");
        }

        int matchedBySku = 0;
        int matchedByName = 0;
        int matchedByNameBase = 0;
        int matchedByModel = 0;
        for (AvailabilityRowMatcher.MatchMethod method : matchedMethods.values()) {
            switch (method) {
                case SKU -> matchedBySku++;
                case NAME -> matchedByName++;
                case BASE -> matchedByNameBase++;
                case MODEL -> matchedByModel++;
            }
        }

        List<Product> toInStock = new ArrayList<>();
        List<Product> toOnOrder = new ArrayList<>();
        int alreadyInStock = 0;
        int alreadyOnOrder = 0;
        int alreadyOutOfStock = 0;
        int unmatchedProducts = 0;

        for (Product product : products) {
            Long id = product.getId();
            boolean matched = matchedIds.contains(id);
            boolean ambiguousProtected = !matched && protectedAmbiguousIds.contains(id);

            if (matched) {
                if (product.getAvailability() == ProductAvailability.IN_STOCK) {
                    alreadyInStock++;
                } else {
                    toInStock.add(product);
                }
            } else if (ambiguousProtected) {
                // Неоднозначные строки без решения администратора — товары не меняются.
            } else {
                unmatchedProducts++;
                if (product.getAvailability() == ProductAvailability.ON_ORDER) {
                    alreadyOnOrder++;
                } else if (product.getAvailability() == ProductAvailability.OUT_OF_STOCK) {
                    alreadyOutOfStock++;
                } else {
                    toOnOrder.add(product);
                }
            }
        }

        if (!dryRun) {
            Instant now = Instant.now();
            List<Product> changed = new ArrayList<>(toInStock.size() + toOnOrder.size());
            for (Product product : toInStock) {
                product.setAvailability(ProductAvailability.IN_STOCK);
                product.setUpdatedAt(now);
                changed.add(product);
            }
            for (Product product : toOnOrder) {
                product.setAvailability(ProductAvailability.ON_ORDER);
                product.setUpdatedAt(now);
                changed.add(product);
            }
            if (!changed.isEmpty()) {
                productRepository.saveAll(changed);
            }
        }

        long elapsed = System.currentTimeMillis() - startTime;
        log.info("{} импорта наличия за {} мс: строк {}, сопоставлено {}, вручную {}, в наличии обновлено {}, "
                        + "под заказ обновлено {}, уже под заказ {}, уже нет в наличии (не изменено) {}, "
                        + "неоднозначных строк {}, похожих строк {}",
                dryRun ? "Dry-run" : "Импорт", elapsed, rows.size(), matchedIds.size(),
                manualMatchedIds.size(), toInStock.size(), toOnOrder.size(), alreadyOnOrder,
                alreadyOutOfStock, ambiguousRows.size(), similarRows.size());

        return new AvailabilityImportResult(
                filename,
                dryRun,
                LocalDateTime.now(),
                rows.size(),
                matchedIds.size(),
                matchedBySku,
                matchedByName,
                matchedByNameBase,
                matchedByModel,
                manualMatchedIds.size(),
                unmatchedProducts,
                toInStock.size(),
                toOnOrder.size(),
                alreadyInStock,
                alreadyOnOrder,
                alreadyOutOfStock,
                protectedAmbiguousIds.size(),
                List.copyOf(ambiguousRows),
                List.copyOf(similarRows),
                List.copyOf(duplicateRows),
                List.copyOf(unmatchedRows)
        );
    }

    private void addManualMatch(
            AvailabilityRow row,
            Long productId,
            Map<Long, AvailabilityRowMatcher.MatchMethod> matchedMethods,
            Set<Long> manualMatchedIds,
            List<AvailabilityImportResult.DuplicateRow> duplicateRows) {
        if (matchedMethods.containsKey(productId) || manualMatchedIds.contains(productId)) {
            duplicateRows.add(new AvailabilityImportResult.DuplicateRow(
                    row.rowNumber(), row.text(), productId));
        } else {
            manualMatchedIds.add(productId);
        }
    }

    private List<AvailabilityImportResult.Candidate> toCandidates(
            List<Product> products, int scorePercent) {
        return products.stream()
                .map(product -> candidate(product, scorePercent))
                .toList();
    }

    private List<AvailabilityImportResult.Candidate> toCandidates(
            List<AvailabilityCandidateFinder.ScoredCandidate> scored) {
        return scored.stream()
                .map(candidate -> candidate(candidate.product(), candidate.scorePercent()))
                .toList();
    }

    private AvailabilityImportResult.Candidate candidate(Product product, int scorePercent) {
        return new AvailabilityImportResult.Candidate(
                product.getId(),
                product.getName(),
                product.getSku(),
                product.getAvailability(),
                product.getSourceSite(),
                scorePercent
        );
    }

    private List<AvailabilityRow> parseRows(InputStream is) {
        List<AvailabilityRow> rows;
        try {
            rows = excelParser.parse(is);
        } catch (AvailabilityImportException e) {
            throw e;
        } catch (Exception e) {
            throw new AvailabilityImportException(
                    "Не удалось прочитать Excel-файл: " + e.getMessage(), e);
        }
        if (rows.isEmpty()) {
            throw new AvailabilityImportException("В файле нет строк с номенклатурой");
        }
        return rows;
    }
}
