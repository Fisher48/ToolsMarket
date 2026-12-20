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
    private final ProductRepository productRepository;

    /**
     * Применяет статусы наличия по таблице остатков. Цены и статус ON_ORDER не меняет.
     */
    @Transactional
    public AvailabilityImportResult importAvailability(InputStream is, String filename)
            throws IOException {
        return runImport(is, filename, false);
    }

    /**
     * Строит отчёт без изменения БД.
     */
    @Transactional(readOnly = true)
    public AvailabilityImportResult dryRunImport(InputStream is, String filename)
            throws IOException {
        return runImport(is, filename, true);
    }

    private AvailabilityImportResult runImport(InputStream is, String filename, boolean dryRun)
            throws IOException {
        long startTime = System.currentTimeMillis();
        List<AvailabilityRow> rows = parseRows(is);
        List<Product> products = productRepository.findAll();
        AvailabilityRowMatcher.Index index = rowMatcher.buildIndex(products);

        Map<Long, AvailabilityRowMatcher.MatchMethod> matchedMethods = new LinkedHashMap<>();
        Set<Long> protectedAmbiguousIds = new LinkedHashSet<>();
        List<AvailabilityImportResult.AmbiguousRow> ambiguousRows = new ArrayList<>();
        List<AvailabilityImportResult.DuplicateRow> duplicateRows = new ArrayList<>();
        List<AvailabilityImportResult.UnmatchedRow> unmatchedRows = new ArrayList<>();

        for (AvailabilityRow row : rows) {
            AvailabilityRowMatcher.Resolution resolution = rowMatcher.resolve(row.text(), index);
            if (resolution.isAmbiguous()) {
                List<Long> ids = resolution.ambiguousCandidates().stream()
                        .map(Product::getId)
                        .toList();
                protectedAmbiguousIds.addAll(ids);
                ambiguousRows.add(new AvailabilityImportResult.AmbiguousRow(
                        row.rowNumber(), row.text(), ids));
                continue;
            }
            if (resolution.isMatched()) {
                Product matched = resolution.product();
                if (matchedMethods.containsKey(matched.getId())) {
                    duplicateRows.add(new AvailabilityImportResult.DuplicateRow(
                            row.rowNumber(), row.text(), matched.getId()));
                } else {
                    matchedMethods.put(matched.getId(), resolution.method());
                }
            } else {
                unmatchedRows.add(new AvailabilityImportResult.UnmatchedRow(
                        row.rowNumber(), row.text()));
            }
        }

        if (matchedMethods.isEmpty()) {
            throw new AvailabilityImportException(
                    "Ни одна строка таблицы не сопоставлена с товарами каталога — импорт отменён");
        }

        int matchedBySku = 0;
        int matchedByName = 0;
        int matchedByNameWithDetails = 0;
        for (AvailabilityRowMatcher.MatchMethod method : matchedMethods.values()) {
            switch (method) {
                case SKU -> matchedBySku++;
                case NAME -> matchedByName++;
                case NAME_WITH_DETAILS -> matchedByNameWithDetails++;
            }
        }

        List<Product> toInStock = new ArrayList<>();
        List<Product> toOutOfStock = new ArrayList<>();
        int alreadyInStock = 0;
        int alreadyOutOfStock = 0;
        int onOrderSkipped = 0;
        int unmatchedProducts = 0;

        for (Product product : products) {
            Long id = product.getId();
            boolean matched = matchedMethods.containsKey(id);
            boolean ambiguousProtected = !matched && protectedAmbiguousIds.contains(id);

            if (matched) {
                if (product.getAvailability() == ProductAvailability.ON_ORDER) {
                    onOrderSkipped++;
                } else if (product.getAvailability() == ProductAvailability.IN_STOCK) {
                    alreadyInStock++;
                } else {
                    toInStock.add(product);
                }
            } else if (ambiguousProtected) {
                if (product.getAvailability() == ProductAvailability.ON_ORDER) {
                    onOrderSkipped++;
                }
            } else {
                unmatchedProducts++;
                if (product.getAvailability() == ProductAvailability.ON_ORDER) {
                    onOrderSkipped++;
                } else if (product.getAvailability() == ProductAvailability.OUT_OF_STOCK) {
                    alreadyOutOfStock++;
                } else {
                    toOutOfStock.add(product);
                }
            }
        }

        if (!dryRun) {
            Instant now = Instant.now();
            List<Product> changed = new ArrayList<>(toInStock.size() + toOutOfStock.size());
            for (Product product : toInStock) {
                product.setAvailability(ProductAvailability.IN_STOCK);
                product.setUpdatedAt(now);
                changed.add(product);
            }
            for (Product product : toOutOfStock) {
                product.setAvailability(ProductAvailability.OUT_OF_STOCK);
                product.setUpdatedAt(now);
                changed.add(product);
            }
            if (!changed.isEmpty()) {
                productRepository.saveAll(changed);
            }
        }

        long elapsed = System.currentTimeMillis() - startTime;
        log.info("{} импорта наличия за {} мс: строк {}, сопоставлено {}, в наличии обновлено {}, "
                        + "нет в наличии обновлено {}, под заказ пропущено {}, неоднозначных строк {}",
                dryRun ? "Dry-run" : "Импорт", elapsed, rows.size(), matchedMethods.size(),
                toInStock.size(), toOutOfStock.size(), onOrderSkipped, ambiguousRows.size());

        return new AvailabilityImportResult(
                filename,
                dryRun,
                LocalDateTime.now(),
                rows.size(),
                matchedMethods.size(),
                matchedBySku,
                matchedByName,
                matchedByNameWithDetails,
                unmatchedProducts,
                toInStock.size(),
                toOutOfStock.size(),
                alreadyInStock,
                alreadyOutOfStock,
                onOrderSkipped,
                protectedAmbiguousIds.size(),
                List.copyOf(ambiguousRows),
                List.copyOf(duplicateRows),
                List.copyOf(unmatchedRows)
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
