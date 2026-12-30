package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.dto.AvailabilityRow;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.models.AvailabilityAliasType;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.models.ProductAvailabilityAlias;
import ru.fisher.ToolsMarket.repository.ProductAvailabilityAliasRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.excel.RowCandidate;
import ru.fisher.ToolsMarket.supplierimport.excel.RowClassifier;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;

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

    private static final String ALIAS_SOURCE = "AVAILABILITY_IMPORT";

    private final AvailabilityExcelParser excelParser;
    private final AvailabilityRowMatcher rowMatcher;
    private final AvailabilityCandidateFinder candidateFinder;
    private final RowClassifier rowClassifier;
    private final ProductRepository productRepository;
    private final ProductAvailabilityAliasRepository aliasRepository;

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
        List<ProductAvailabilityAlias> aliases = aliasRepository.findAll();
        AvailabilityRowMatcher.Index index = rowMatcher.buildIndex(products, aliases);
        AvailabilityCandidateFinder.Index candidateIndex = candidateFinder.buildIndex(products);
        Map<Long, AvailabilityRowMatcher.MatchMethod> matchedMethods = new LinkedHashMap<>();
        Set<Long> manualMatchedIds = new LinkedHashSet<>();
        Set<Long> protectedAmbiguousIds = new LinkedHashSet<>();
        Set<Long> protectedSimilarIds = new LinkedHashSet<>();
        List<PendingAlias> pendingAliases = new ArrayList<>();
        List<AvailabilityImportResult.AmbiguousRow> ambiguousRows = new ArrayList<>();
        List<AvailabilityImportResult.SimilarRow> similarRows = new ArrayList<>();
        List<AvailabilityImportResult.DuplicateRow> duplicateRows = new ArrayList<>();
        List<AvailabilityImportResult.UnmatchedRow> unmatchedRows = new ArrayList<>();
        List<AvailabilityImportResult.SkippedRow> skippedRows = new ArrayList<>();
        Set<Long> protectedSkippedIds = new LinkedHashSet<>();

        for (AvailabilityRow row : rows) {
            Long decision = safeDecisions.get(row.rowNumber());
            RowCandidate classified = rowClassifier.classify(
                    row.rowNumber(), row.text(), row.article(), false);
            if (classified.skipped()) {
                if (decision != null) {
                    throw new AvailabilityImportException(
                            "Решение для строки " + row.rowNumber()
                                    + " относится к товару, пропущенному фильтром");
                }
                skippedRows.add(new AvailabilityImportResult.SkippedRow(
                        row.rowNumber(), row.text(), row.article(),
                        classified.status() == ImportItemStatus.SKIPPED_PART
                                ? "Запчасть" : "Стоп-слово"));
                protectProductsForSkippedRow(row, index, protectedSkippedIds);
                continue;
            }
            AvailabilityRowMatcher.Resolution resolution = rowMatcher.resolveRow(row, index);

            if (resolution.isAmbiguous()) {
                List<AvailabilityImportResult.Candidate> candidates =
                        toCandidates(resolution.ambiguousCandidates(), 0);
                if (decision != null) {
                    if (candidates.stream().noneMatch(c -> c.productId().equals(decision))) {
                        throw new AvailabilityImportException(
                                "Товар #" + decision + " не среди кандидатов строки " + row.rowNumber());
                    }
                    boolean added = addManualMatch(
                            row, decision, matchedMethods, manualMatchedIds, duplicateRows);
                    if (added) {
                        collectAliases(row, decision, false, pendingAliases);
                    }
                } else {
                    protectedAmbiguousIds.addAll(resolution.ambiguousCandidates().stream()
                            .map(Product::getId)
                            .toList());
                    ambiguousRows.add(new AvailabilityImportResult.AmbiguousRow(
                            row.rowNumber(), row.text(), row.article(), candidates));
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
                            row.rowNumber(), row.text(), row.article(), matched.getId()));
                } else {
                    matchedMethods.put(matched.getId(), resolution.method());
                    collectAliases(row, matched.getId(), decision == null, pendingAliases);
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
                boolean added = addManualMatch(
                        row, decision, matchedMethods, manualMatchedIds, duplicateRows);
                if (added) {
                    collectAliases(row, decision, false, pendingAliases);
                }
            } else if (!candidates.isEmpty()) {
                similarRows.add(new AvailabilityImportResult.SimilarRow(
                        row.rowNumber(), row.text(), row.article(), candidates));
                for (AvailabilityCandidateFinder.ScoredCandidate candidate : scored) {
                    protectedSimilarIds.add(candidate.product().getId());
                }
            } else {
                unmatchedRows.add(new AvailabilityImportResult.UnmatchedRow(
                        row.rowNumber(), row.text(), row.article()));
            }
        }

        Set<Long> matchedIds = new LinkedHashSet<>(matchedMethods.keySet());
        matchedIds.addAll(manualMatchedIds);
        protectedAmbiguousIds.removeAll(matchedIds);
        protectedSimilarIds.removeAll(matchedIds);
        protectedSimilarIds.removeAll(protectedAmbiguousIds);
        protectedSkippedIds.removeAll(matchedIds);

        if (matchedIds.isEmpty()) {
            if (!rows.isEmpty() && skippedRows.size() == rows.size()) {
                throw new AvailabilityImportException(
                        "Все строки файла отфильтрованы (стоп-слова и запчасти) — импорт отменён");
            }
            throw new AvailabilityImportException(
                    "Ни одна строка таблицы не сопоставлена с товарами каталога — импорт отменён");
        }

        int matchedBySku = 0;
        int matchedByArticle = 0;
        int matchedByAlias = 0;
        int matchedByCode = 0;
        int matchedByName = 0;
        int matchedByNameBase = 0;
        int matchedByModel = 0;
        for (AvailabilityRowMatcher.MatchMethod method : matchedMethods.values()) {
            switch (method) {
                case ARTICLE -> matchedByArticle++;
                case SKU -> matchedBySku++;
                case ALIAS -> matchedByAlias++;
                case CODE -> matchedByCode++;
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
            boolean similarProtected = !matched && protectedSimilarIds.contains(id);
            boolean skippedProtected = !matched && protectedSkippedIds.contains(id);

            if (matched) {
                if (product.getAvailability() == ProductAvailability.IN_STOCK) {
                    alreadyInStock++;
                } else {
                    toInStock.add(product);
                }
            } else if (ambiguousProtected || similarProtected || skippedProtected) {
                // Неоднозначные, похожие и пропущенные фильтром строки — товары не меняются.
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
            saveAliases(pendingAliases, aliases, products);
        }

        long elapsed = System.currentTimeMillis() - startTime;
        log.info("{} импорта наличия за {} мс: строк {}, сопоставлено {}, вручную {}, в наличии обновлено {}, "
                        + "под заказ обновлено {}, уже под заказ {}, уже нет в наличии (не изменено) {}, "
                        + "неоднозначных строк {}, похожих строк {}, несопоставленных строк {}, "
                        + "пропущено строк {}, защищено товаров по пропущенным строкам {}, алиасов сохранено {}",
                dryRun ? "Dry-run" : "Импорт", elapsed, rows.size(), matchedIds.size(),
                manualMatchedIds.size(), toInStock.size(), toOnOrder.size(), alreadyOnOrder,
                alreadyOutOfStock, ambiguousRows.size(), similarRows.size(), unmatchedRows.size(),
                skippedRows.size(), protectedSkippedIds.size(), pendingAliases.size());

        return new AvailabilityImportResult(
                filename,
                dryRun,
                LocalDateTime.now(),
                rows.size(),
                matchedIds.size(),
                matchedBySku,
                matchedByArticle,
                matchedByAlias,
                matchedByCode,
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
                protectedSimilarIds.size(),
                List.copyOf(ambiguousRows),
                List.copyOf(similarRows),
                List.copyOf(duplicateRows),
                List.copyOf(unmatchedRows),
                List.copyOf(skippedRows)
        );
    }

    private void protectProductsForSkippedRow(
            AvailabilityRow row,
            AvailabilityRowMatcher.Index index,
            Set<Long> protectedSkippedIds) {
        AvailabilityRowMatcher.Resolution resolution = rowMatcher.resolveRow(row, index);
        if (resolution.isMatched()) {
            Long productId = resolution.product() == null ? null : resolution.product().getId();
            if (productId != null) {
                protectedSkippedIds.add(productId);
            }
        } else if (resolution.isAmbiguous()) {
            for (Product product : resolution.ambiguousCandidates()) {
                if (product != null && product.getId() != null) {
                    protectedSkippedIds.add(product.getId());
                }
            }
        }
    }

    private boolean addManualMatch(
            AvailabilityRow row,
            Long productId,
            Map<Long, AvailabilityRowMatcher.MatchMethod> matchedMethods,
            Set<Long> manualMatchedIds,
            List<AvailabilityImportResult.DuplicateRow> duplicateRows) {
        if (matchedMethods.containsKey(productId) || manualMatchedIds.contains(productId)) {
            duplicateRows.add(new AvailabilityImportResult.DuplicateRow(
                    row.rowNumber(), row.text(), row.article(), productId));
            return false;
        }
        manualMatchedIds.add(productId);
        return true;
    }

    private void collectAliases(
            AvailabilityRow row, Long productId, boolean auto,
            List<PendingAlias> pendingAliases) {
        String articleRaw = row.article() == null ? "" : row.article().strip();
        String articleNormalized = AvailabilityRowMatcher.normalizeSku(articleRaw);
        if (!articleNormalized.isEmpty()) {
            pendingAliases.add(new PendingAlias(
                    productId,
                    AvailabilityAliasType.SKU,
                    limit(articleRaw, 1024),
                    limit(articleNormalized, 512),
                    auto));

            for (String token : AvailabilityRowMatcher.extractCodeTokens(articleRaw)) {
                String normalized = AvailabilityRowMatcher.normalizeCode(token);
                if (normalized.isEmpty()) {
                    continue;
                }
                pendingAliases.add(new PendingAlias(
                        productId,
                        AvailabilityAliasType.CODE,
                        limit(token, 1024),
                        limit(normalized, 512),
                        auto));
            }
        }

        String textRaw = row.text() == null ? "" : row.text().strip();
        String nameNormalized = AvailabilityRowMatcher.normalizeName(textRaw);
        if (!nameNormalized.isEmpty()) {
            pendingAliases.add(new PendingAlias(
                    productId,
                    AvailabilityAliasType.NAME,
                    limit(textRaw, 1024),
                    limit(nameNormalized, 512),
                    auto));
        }
    }

    private void saveAliases(
            List<PendingAlias> pendingAliases,
            List<ProductAvailabilityAlias> existingAliases,
            List<Product> products) {
        if (pendingAliases.isEmpty()) {
            return;
        }
        Map<String, Set<Long>> realSkuOwners = new LinkedHashMap<>();
        Map<String, Set<Long>> realCodeOwners = new LinkedHashMap<>();
        for (Product product : products) {
            if (product.getId() == null) {
                continue;
            }
            String sku = AvailabilityRowMatcher.normalizeSku(product.getSku());
            if (!sku.isEmpty()) {
                realSkuOwners.computeIfAbsent(sku, key -> new LinkedHashSet<>())
                        .add(product.getId());
            }
            String skuCode = AvailabilityRowMatcher.normalizeCode(product.getSku());
            if (!skuCode.isEmpty()) {
                realCodeOwners.computeIfAbsent(skuCode, key -> new LinkedHashSet<>())
                        .add(product.getId());
            }
        }

        Map<AliasKey, ProductAvailabilityAlias> byKey = new LinkedHashMap<>();
        Map<OwnerKey, Set<Long>> existingOwners = new LinkedHashMap<>();
        if (existingAliases != null) {
            for (ProductAvailabilityAlias alias : existingAliases) {
                if (alias.getProductId() == null || alias.getAliasType() == null
                        || alias.getNormalizedValue() == null) {
                    continue;
                }
                byKey.put(new AliasKey(
                        alias.getProductId(), alias.getAliasType(), alias.getNormalizedValue()), alias);
                if (alias.getAliasType() == AvailabilityAliasType.SKU
                        || alias.getAliasType() == AvailabilityAliasType.CODE) {
                    existingOwners
                            .computeIfAbsent(new OwnerKey(
                                    alias.getAliasType(), alias.getNormalizedValue()),
                                    key -> new LinkedHashSet<>())
                            .add(alias.getProductId());
                }
            }
        }

        Instant now = Instant.now();
        Set<AliasKey> processed = new HashSet<>();
        Map<OwnerKey, Set<Long>> pendingOwners = new LinkedHashMap<>();
        List<ProductAvailabilityAlias> toSave = new ArrayList<>();
        for (PendingAlias pending : pendingAliases) {
            AliasKey key = new AliasKey(
                    pending.productId(), pending.type(), pending.normalizedValue());
            if (!processed.add(key)) {
                continue;
            }
            if (pending.type() == AvailabilityAliasType.SKU
                    || pending.type() == AvailabilityAliasType.CODE) {
                OwnerKey ownerKey = new OwnerKey(pending.type(), pending.normalizedValue());
                if (hasOtherOwner(realSkuOwners, realCodeOwners,
                        pending.type(), pending.normalizedValue(), pending.productId())
                        || hasOtherOwner(existingOwners, ownerKey, pending.productId())
                        || hasOtherOwner(pendingOwners, ownerKey, pending.productId())) {
                    continue;
                }
                pendingOwners.computeIfAbsent(ownerKey, key0 -> new LinkedHashSet<>())
                        .add(pending.productId());
            }
            ProductAvailabilityAlias alias = byKey.get(key);
            if (alias != null) {
                alias.setRawValue(pending.rawValue());
                alias.setLastSeenAt(now);
                toSave.add(alias);
            } else {
                ProductAvailabilityAlias created = ProductAvailabilityAlias.builder()
                        .productId(pending.productId())
                        .aliasType(pending.type())
                        .rawValue(pending.rawValue())
                        .normalizedValue(pending.normalizedValue())
                        .source(ALIAS_SOURCE)
                        .autoMatched(pending.autoMatched())
                        .createdAt(now)
                        .lastSeenAt(now)
                        .build();
                byKey.put(key, created);
                toSave.add(created);
            }
        }
        if (!toSave.isEmpty()) {
            aliasRepository.saveAll(toSave);
        }
    }

    private boolean hasOtherOwner(
            Map<String, Set<Long>> skuOwners,
            Map<String, Set<Long>> codeOwners,
            AvailabilityAliasType type,
            String normalizedValue,
            Long productId) {
        Set<Long> owners = type == AvailabilityAliasType.SKU
                ? skuOwners.get(normalizedValue)
                : type == AvailabilityAliasType.CODE
                ? codeOwners.get(normalizedValue)
                : null;
        return hasOtherOwner(owners, productId);
    }

    private boolean hasOtherOwner(
            Map<OwnerKey, Set<Long>> ownersByKey,
            OwnerKey key,
            Long productId) {
        return hasOtherOwner(ownersByKey.get(key), productId);
    }

    private boolean hasOtherOwner(Set<Long> owners, Long productId) {
        if (owners == null || owners.isEmpty()) {
            return false;
        }
        for (Long owner : owners) {
            if (owner != null && !owner.equals(productId)) {
                return true;
            }
        }
        return false;
    }

    private String limit(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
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

    private record PendingAlias(
            Long productId,
            AvailabilityAliasType type,
            String rawValue,
            String normalizedValue,
            boolean autoMatched
    ) {
    }

    private record AliasKey(
            Long productId,
            AvailabilityAliasType type,
            String normalizedValue
    ) {
    }

    private record OwnerKey(
            AvailabilityAliasType type,
            String normalizedValue
    ) {
    }
}
