package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.dto.AvailabilityRow;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.models.AvailabilityAliasType;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.models.ProductAvailabilityAlias;
import ru.fisher.ToolsMarket.repository.ProductAvailabilityAliasRepository;
import ru.fisher.ToolsMarket.repository.ProductRepository;
import ru.fisher.ToolsMarket.supplierimport.excel.RowClassifier;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AvailabilityImportServiceTest {

    @Mock
    private AvailabilityExcelParser parser;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private ProductAvailabilityAliasRepository aliasRepository;

    private AvailabilityImportService service;

    @BeforeEach
    void setUp() {
        service = new AvailabilityImportService(
                parser, new AvailabilityRowMatcher(), new AvailabilityCandidateFinder(),
                new RowClassifier(), productRepository, aliasRepository);
    }

    private Product product(long id, String sku, String name, ProductAvailability availability) {
        return Product.builder()
                .id(id)
                .sku(sku)
                .name(name)
                .availability(availability)
                .build();
    }

    private void stubRows(AvailabilityRow... rows) throws Exception {
        when(parser.parse(any())).thenReturn(List.of(rows));
    }

    @Test
    void dryRunCalculatesTransitionsWithoutChangingOrSavingProducts() throws Exception {
        Product skuMatch = product(1L, "ABC-1", "Дрель", ProductAvailability.OUT_OF_STOCK);
        Product alreadyInStock = product(2L, "ABC-2", "Пила", ProductAvailability.IN_STOCK);
        Product onOrderMatched = product(3L, "ABC-3", "Шуруповерт", ProductAvailability.ON_ORDER);
        Product unmatched = product(4L, "ABC-4", "Молоток", ProductAvailability.IN_STOCK);
        Product alreadyOut = product(5L, "ABC-5", "Рубанок", ProductAvailability.OUT_OF_STOCK);
        Product onOrderUnmatched = product(6L, "ABC-6", "Уровень", ProductAvailability.ON_ORDER);
        Product ambiguousFirst = product(7L, "ABC-7", "Триммер", ProductAvailability.IN_STOCK);
        Product ambiguousSecond = product(8L, "ABC-8", "Триммер", ProductAvailability.OUT_OF_STOCK);
        Product byNameWithDetails = product(9L, "ABC-9", "Двигатель DM720", ProductAvailability.OUT_OF_STOCK);
        Product byExactName = product(10L, "ABC-10", "Пила цепная", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1 аккумуляторная"),
                new AvailabilityRow(2, "ABC-2"),
                new AvailabilityRow(3, "ABC-3"),
                new AvailabilityRow(4, "Двигатель DM720 (бензиновый)"),
                new AvailabilityRow(5, "Триммер"),
                new AvailabilityRow(6, "ABC-1"),
                new AvailabilityRow(7, "  ПИЛА ЦЕПНАЯ "),
                new AvailabilityRow(8, "Несуществующий товар")
        ));
        when(productRepository.findAll()).thenReturn(List.of(
                skuMatch, alreadyInStock, onOrderMatched, unmatched, alreadyOut,
                onOrderUnmatched, ambiguousFirst, ambiguousSecond, byNameWithDetails, byExactName));

        AvailabilityImportResult result = service.dryRunImport(new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.dryRun()).isTrue();
        assertThat(result.totalRows()).isEqualTo(8);
        assertThat(result.matchedProducts()).isEqualTo(5);
        assertThat(result.matchedBySku()).isEqualTo(3);
        assertThat(result.matchedByName()).isEqualTo(1);
        assertThat(result.matchedByNameBase()).isEqualTo(1);
        assertThat(result.unmatchedProducts()).isEqualTo(3);
        assertThat(result.inStockUpdated()).isEqualTo(3);
        assertThat(result.onOrderUpdated()).isEqualTo(1);
        assertThat(result.alreadyInStock()).isEqualTo(2);
        assertThat(result.alreadyOnOrder()).isEqualTo(1);
        assertThat(result.alreadyOutOfStock()).isEqualTo(1);
        assertThat(result.protectedAmbiguousProducts()).isEqualTo(2);
        assertThat(result.ambiguousRows()).hasSize(1);
        assertThat(result.ambiguousRows().get(0).rowNumber()).isEqualTo(5);
        assertThat(result.ambiguousRows().get(0).text()).isEqualTo("Триммер");
        assertThat(result.ambiguousRows().get(0).candidates())
                .extracting(AvailabilityImportResult.Candidate::productId)
                .containsExactly(7L, 8L);
        assertThat(result.duplicateRows()).containsExactly(
                new AvailabilityImportResult.DuplicateRow(6, "ABC-1", 1L));
        assertThat(result.unmatchedRows()).containsExactly(
                new AvailabilityImportResult.UnmatchedRow(8, "Несуществующий товар"));
        assertThat(skuMatch.getAvailability()).isEqualTo(ProductAvailability.OUT_OF_STOCK);
        assertThat(unmatched.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(byNameWithDetails.getAvailability()).isEqualTo(ProductAvailability.OUT_OF_STOCK);
        assertThat(alreadyOut.getAvailability()).isEqualTo(ProductAvailability.OUT_OF_STOCK);
        assertThat(skuMatch.getUpdatedAt()).isNull();
        assertThat(unmatched.getUpdatedAt()).isNull();
        assertThat(alreadyOut.getUpdatedAt()).isNull();
        verify(productRepository, never()).saveAll(any());
    }

    @Test
    void realImportUpdatesOnlyMatchedAndUnmatchedNonProtectedProducts() throws Exception {
        Product toInStock = product(1L, "ABC-1", "Дрель", ProductAvailability.OUT_OF_STOCK);
        Product toOnOrder = product(2L, "ABC-2", "Пила", ProductAvailability.IN_STOCK);
        Product onOrderMatched = product(3L, "ABC-3", "Шуруповерт", ProductAvailability.ON_ORDER);
        Product ambiguousFirst = product(4L, "ABC-4", "Триммер", ProductAvailability.IN_STOCK);
        Product ambiguousSecond = product(5L, "ABC-5", "Триммер", ProductAvailability.OUT_OF_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1"),
                new AvailabilityRow(2, "ABC-3"),
                new AvailabilityRow(3, "Триммер")
        ));
        when(productRepository.findAll()).thenReturn(List.of(
                toInStock, toOnOrder, onOrderMatched, ambiguousFirst, ambiguousSecond));

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.dryRun()).isFalse();
        assertThat(result.inStockUpdated()).isEqualTo(2);
        assertThat(result.onOrderUpdated()).isEqualTo(1);
        assertThat(toInStock.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(toInStock.getUpdatedAt()).isNotNull();
        assertThat(onOrderMatched.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(onOrderMatched.getUpdatedAt()).isNotNull();
        assertThat(toOnOrder.getAvailability()).isEqualTo(ProductAvailability.ON_ORDER);
        assertThat(toOnOrder.getUpdatedAt()).isNotNull();
        assertThat(ambiguousFirst.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(ambiguousSecond.getAvailability()).isEqualTo(ProductAvailability.OUT_OF_STOCK);
        verify(productRepository).saveAll(List.of(toInStock, onOrderMatched, toOnOrder));
    }

    @Test
    void absentOutOfStockStaysUnchangedAndMatchedOnOrderBecomesInStock() throws Exception {
        Product absentOutOfStock = product(1L, "ABC-1", "Дрель", ProductAvailability.OUT_OF_STOCK);
        Product matchedOnOrder = product(2L, "ABC-2", "Пила", ProductAvailability.ON_ORDER);
        Product absentOnOrder = product(3L, "ABC-3", "Шуруповерт", ProductAvailability.ON_ORDER);
        when(parser.parse(any())).thenReturn(List.of(new AvailabilityRow(1, "ABC-2")));
        when(productRepository.findAll()).thenReturn(List.of(
                absentOutOfStock, matchedOnOrder, absentOnOrder));

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.inStockUpdated()).isEqualTo(1);
        assertThat(result.onOrderUpdated()).isZero();
        assertThat(result.alreadyOnOrder()).isEqualTo(1);
        assertThat(result.alreadyOutOfStock()).isEqualTo(1);
        assertThat(absentOutOfStock.getAvailability()).isEqualTo(ProductAvailability.OUT_OF_STOCK);
        assertThat(absentOutOfStock.getUpdatedAt()).isNull();
        assertThat(matchedOnOrder.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(matchedOnOrder.getUpdatedAt()).isNotNull();
        assertThat(absentOnOrder.getAvailability()).isEqualTo(ProductAvailability.ON_ORDER);
        assertThat(absentOnOrder.getUpdatedAt()).isNull();
        verify(productRepository).saveAll(List.of(matchedOnOrder));
    }

    @Test
    void realImportDoesNotSaveWhenNothingChanges() throws Exception {
        Product inStock = product(1L, "ABC-1", "Дрель", ProductAvailability.IN_STOCK);
        Product absentOnOrder = product(2L, "ABC-2", "Пила", ProductAvailability.ON_ORDER);
        Product absentOutOfStock = product(3L, "ABC-3", "Шуруповерт", ProductAvailability.OUT_OF_STOCK);
        when(parser.parse(any())).thenReturn(List.of(new AvailabilityRow(1, "ABC-1")));
        when(productRepository.findAll()).thenReturn(List.of(
                inStock, absentOnOrder, absentOutOfStock));

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.alreadyOutOfStock()).isEqualTo(1);
        assertThat(absentOutOfStock.getAvailability()).isEqualTo(ProductAvailability.OUT_OF_STOCK);
        verify(productRepository, never()).saveAll(any());
    }

    @Test
    void emptyRowsAbortImportWithoutSaving() throws Exception {
        when(parser.parse(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.importAvailability(new ByteArrayInputStream(new byte[]{1}), "stock.xlsx"))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("нет строк");

        verify(productRepository, never()).findAll();
        verify(productRepository, never()).saveAll(any());
    }

    @Test
    void zeroMatchedAbortsImportAndKeepsStatuses() throws Exception {
        Product first = product(1L, "ABC-1", "Дрель", ProductAvailability.IN_STOCK);
        Product second = product(2L, "ABC-2", "Пила", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(new AvailabilityRow(1, "Нет такого товара")));
        when(productRepository.findAll()).thenReturn(List.of(first, second));

        assertThatThrownBy(() -> service.importAvailability(new ByteArrayInputStream(new byte[]{1}), "stock.xlsx"))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("отменён");

        assertThat(first.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(second.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        verify(productRepository, never()).saveAll(any());
    }

    @Test
    void parserExceptionPropagates() throws Exception {
        when(parser.parse(any())).thenThrow(new AvailabilityImportException("В столбце A не найден заголовок"));

        assertThatThrownBy(() -> service.dryRunImport(new ByteArrayInputStream(new byte[]{1}), "stock.xlsx"))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("заголовок");
    }

    @Test
    void unexpectedParserFailureIsWrapped() throws Exception {
        when(parser.parse(any())).thenThrow(new IllegalStateException("битый файл"));

        assertThatThrownBy(() -> service.dryRunImport(new ByteArrayInputStream(new byte[]{1}), "stock.xlsx"))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("битый файл")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void manualDecisionResolvesAmbiguousRowAndReleasesOtherCandidate() throws Exception {
        Product selected = product(1L, "A-1", "Триммер садовый 500 Вт (A)", ProductAvailability.OUT_OF_STOCK);
        Product other = product(2L, "A-2", "Триммер садовый 500 Вт (B)", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "Триммер садовый 500 Вт")
        ));
        when(productRepository.findAll()).thenReturn(List.of(selected, other));

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1, 1L));

        assertThat(result.manualMatches()).isEqualTo(1);
        assertThat(result.matchedProducts()).isEqualTo(1);
        assertThat(result.inStockUpdated()).isEqualTo(1);
        assertThat(result.onOrderUpdated()).isEqualTo(1);
        assertThat(result.protectedAmbiguousProducts()).isZero();
        assertThat(result.ambiguousRows()).isEmpty();
        assertThat(selected.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(other.getAvailability()).isEqualTo(ProductAvailability.ON_ORDER);
        verify(productRepository).saveAll(List.of(selected, other));
    }

    @Test
    void manualDecisionSelectsSimilarProductForUnmatchedRow() throws Exception {
        Product similar = product(2L, "42231100",
                "Отвёртка Bohrer Комфорт PH 1х75 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)",
                ProductAvailability.OUT_OF_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1,
                        "Отвёртка Bohrer Комфорт PH 1х100 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)")
        ));
        when(productRepository.findAll()).thenReturn(List.of(similar));

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1, 2L));

        assertThat(result.manualMatches()).isEqualTo(1);
        assertThat(result.matchedProducts()).isEqualTo(1);
        assertThat(result.inStockUpdated()).isEqualTo(1);
        assertThat(result.similarRows()).isEmpty();
        assertThat(result.unmatchedRows()).isEmpty();
        assertThat(similar.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
    }

    @Test
    void previewShowsSimilarRowsSeparatelyFromUnmatchedRows() throws Exception {
        Product auto = product(1L, "ABC-1", "Дрель ударная 750 Вт", ProductAvailability.IN_STOCK);
        Product similar = product(2L, "42231100",
                "Отвёртка Bohrer Комфорт PH 1х75 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)",
                ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1"),
                new AvailabilityRow(2,
                        "Отвёртка Bohrer Комфорт PH 1х100 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)")
        ));
        when(productRepository.findAll()).thenReturn(List.of(auto, similar));

        AvailabilityImportResult result = service.dryRunImport(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.matchedProducts()).isEqualTo(1);
        assertThat(result.similarRows()).hasSize(1);
        assertThat(result.similarRows().get(0).rowNumber()).isEqualTo(2);
        assertThat(result.similarRows().get(0).candidates())
                .extracting(AvailabilityImportResult.Candidate::productId)
                .contains(2L);
        assertThat(result.unmatchedRows()).isEmpty();
        assertThat(result.unmatchedProducts()).isZero();
        assertThat(result.onOrderUpdated()).isZero();
        assertThat(result.protectedSimilarProducts()).isEqualTo(1);
        assertThat(similar.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
    }

    @Test
    void similarCandidateWithDifferentDiameterBecomesUnmatched() throws Exception {
        Product auto = product(1L, "ABC-1", "Дрель", ProductAvailability.IN_STOCK);
        Product existing = product(1956L, "75251046",
                "Электрод графитовый Bohrer B46 RC d=2.5",
                ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1"),
                new AvailabilityRow(1511,
                        "Электрод графитовый Bohrer B46 RC d=3.0", "75301046")));
        when(productRepository.findAll()).thenReturn(List.of(auto, existing));

        AvailabilityImportResult result = service.dryRunImport(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.matchedProducts()).isEqualTo(1);
        assertThat(result.similarRows()).isEmpty();
        assertThat(result.unmatchedRows()).containsExactly(
                new AvailabilityImportResult.UnmatchedRow(1511,
                        "Электрод графитовый Bohrer B46 RC d=3.0", "75301046"));
        assertThat(result.protectedSimilarProducts()).isZero();
    }

    @Test
    void filteredStopWordRowIsSkippedAndProtectsExistingProduct() throws Exception {
        Product active = product(1L, "ABC-1", "Дрель", ProductAvailability.OUT_OF_STOCK);
        Product filter = product(2L, "FILTER-1", "Фильтр масляный", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1"),
                new AvailabilityRow(2, "Фильтр масляный", "FILTER-1")));
        when(productRepository.findAll()).thenReturn(List.of(active, filter));

        AvailabilityImportResult result = service.dryRunImport(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.totalRows()).isEqualTo(2);
        assertThat(result.matchedProducts()).isEqualTo(1);
        assertThat(result.inStockUpdated()).isEqualTo(1);
        assertThat(result.onOrderUpdated()).isZero();
        assertThat(result.skippedRows()).containsExactly(
                new AvailabilityImportResult.SkippedRow(
                        2, "Фильтр масляный", "FILTER-1", "Стоп-слово"));
        assertThat(result.unmatchedRows()).isEmpty();
        assertThat(result.similarRows()).isEmpty();
        assertThat(active.getAvailability()).isEqualTo(ProductAvailability.OUT_OF_STOCK);
        assertThat(filter.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
    }

    @Test
    void sparePartRowIsSkippedWithPartReason() throws Exception {
        Product active = product(1L, "ABC-1", "Дрель", ProductAvailability.IN_STOCK);
        String text = "HAG13125TJE-19 КОРПУС РЕДУКТОРА /HEAD SHELL/ HANSKONNER";
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1"),
                new AvailabilityRow(2, text, "HAG13125TJE-19")));
        when(productRepository.findAll()).thenReturn(List.of(active));

        AvailabilityImportResult result = service.dryRunImport(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.matchedProducts()).isEqualTo(1);
        assertThat(result.skippedRows()).containsExactly(
                new AvailabilityImportResult.SkippedRow(
                        2, text, "HAG13125TJE-19", "Запчасть"));
        assertThat(result.unmatchedRows()).isEmpty();
        assertThat(result.similarRows()).isEmpty();
    }

    @Test
    void skippedRowDoesNotSaveAlias() throws Exception {
        Product active = product(1L, "ABC-1", "Дрель", ProductAvailability.IN_STOCK);
        Product filter = product(2L, "FILTER-1", "Фильтр масляный", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1"),
                new AvailabilityRow(2, "Фильтр масляный", "FILTER-1")));
        when(productRepository.findAll()).thenReturn(List.of(active, filter));
        when(aliasRepository.findAll()).thenReturn(List.of());

        service.importAvailability(new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        List<ProductAvailabilityAlias> saved = savedAliases();
        assertThat(saved).isNotEmpty();
        assertThat(saved).noneMatch(alias -> Long.valueOf(2L).equals(alias.getProductId()));
    }

    @Test
    void allFilteredRowsAreRejected() throws Exception {
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "Фильтр масляный", "FILTER-1")));
        when(productRepository.findAll()).thenReturn(List.of());

        assertThatThrownBy(() -> service.dryRunImport(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx"))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("Все строки файла отфильтрованы");
    }

    @Test
    void decisionForFilteredRowIsRejected() throws Exception {
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "Фильтр масляный", "FILTER-1")));
        when(productRepository.findAll()).thenReturn(List.of());

        assertThatThrownBy(() -> service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1, 1L)))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("пропущенному фильтром");
    }

    @Test
    void manualDecisionOutsideCandidatesIsRejectedWithoutSaving() throws Exception {
        Product first = product(1L, "A-1", "Триммер садовый 500 Вт (A)", ProductAvailability.IN_STOCK);
        Product second = product(2L, "A-2", "Триммер садовый 500 Вт (B)", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "Триммер садовый 500 Вт")
        ));
        when(productRepository.findAll()).thenReturn(List.of(first, second));

        assertThatThrownBy(() -> service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1, 999L)))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("не среди кандидатов");

        assertThat(first.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        assertThat(second.getAvailability()).isEqualTo(ProductAvailability.IN_STOCK);
        verify(productRepository, never()).saveAll(any());
    }

    @Test
    void manualDecisionForSimilarRowMustBeAmongCandidates() throws Exception {
        Product similar = product(2L, "42231100",
                "Отвёртка Bohrer Комфорт PH 1х75 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)",
                ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1,
                        "Отвёртка Bohrer Комфорт PH 1х100 мм магнитная (сталь CrV) трехкомпонентная рукоятка (240/12/1)")
        ));
        when(productRepository.findAll()).thenReturn(List.of(similar));

        assertThatThrownBy(() -> service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1, 999L)))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("не среди похожих кандидатов");
        verify(productRepository, never()).saveAll(any());
    }

    @Test
    void manualDecisionDuplicateWithAutoMatchIsReported() throws Exception {
        Product product = product(1L, "ABC-1", "Дрель ударная 750 Вт", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1"),
                new AvailabilityRow(2, "Дрель ударная 700 Вт")
        ));
        when(productRepository.findAll()).thenReturn(List.of(product));

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(2, 1L));

        assertThat(result.manualMatches()).isZero();
        assertThat(result.duplicateRows()).hasSize(1);
        assertThat(result.duplicateRows().get(0).rowNumber()).isEqualTo(2);
        assertThat(result.matchedProducts()).isEqualTo(1);
    }

    @Test
    void decisionForUnknownRowIsRejected() throws Exception {
        when(parser.parse(any())).thenReturn(List.of(new AvailabilityRow(1, "ABC-1")));

        assertThatThrownBy(() -> service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(99, 1L)))
                .isInstanceOf(AvailabilityImportException.class)
                .hasMessageContaining("строки 99");
        verify(productRepository, never()).findAll();
    }

    @Test
    void realImportSavesArticleNameAndArticleCodeAliasesOnly() throws Exception {
        Product product = product(1L, "ABC-1", "Старое название", ProductAvailability.OUT_OF_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "ABC-1 Новое название 110мм HCD20280BLC", "ABC-1")));
        when(productRepository.findAll()).thenReturn(List.of(product));
        when(aliasRepository.findAll()).thenReturn(List.of());

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        assertThat(result.matchedByArticle()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ProductAvailabilityAlias>> captor =
                ArgumentCaptor.forClass(Iterable.class);
        verify(aliasRepository).saveAll(captor.capture());
        List<ProductAvailabilityAlias> saved = new java.util.ArrayList<>();
        captor.getValue().forEach(saved::add);

        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.SKU);
            assertThat(alias.getNormalizedValue()).isEqualTo("abc-1");
            assertThat(alias.isAutoMatched()).isTrue();
        });
        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.NAME);
            assertThat(alias.getNormalizedValue())
                    .isEqualTo("abc 1 новое название 110мм hcd20280blc");
            assertThat(alias.isAutoMatched()).isTrue();
        });
        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.CODE);
            assertThat(alias.getNormalizedValue()).isEqualTo("ABC1");
        });
        assertThat(saved)
                .noneSatisfy(alias -> assertThat(alias.getNormalizedValue())
                        .isIn("HCD20280BLC", "110MM"));
    }

    @Test
    void dryRunDoesNotSaveAliases() throws Exception {
        Product product = product(1L, "ABC-1", "Дрель", ProductAvailability.OUT_OF_STOCK);
        when(parser.parse(any())).thenReturn(List.of(new AvailabilityRow(1, "Дрель", "ABC-1")));
        when(productRepository.findAll()).thenReturn(List.of(product));

        service.dryRunImport(new ByteArrayInputStream(new byte[]{1}), "stock.xlsx");

        verify(aliasRepository, never()).saveAll(any());
    }

    @Test
    void manualDecisionSavesAliasAsManual() throws Exception {
        Product selected = product(1L, "A-1", "Триммер садовый 500 Вт (A)", ProductAvailability.OUT_OF_STOCK);
        Product other = product(2L, "A-2", "Триммер садовый 500 Вт (B)", ProductAvailability.IN_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "Триммер садовый 500 Вт")));
        when(productRepository.findAll()).thenReturn(List.of(selected, other));

        service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1, 1L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ProductAvailabilityAlias>> captor =
                ArgumentCaptor.forClass(Iterable.class);
        verify(aliasRepository).saveAll(captor.capture());
        List<ProductAvailabilityAlias> saved = new java.util.ArrayList<>();
        captor.getValue().forEach(saved::add);

        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.NAME);
            assertThat(alias.getNormalizedValue()).isEqualTo("триммер садовый 500 вт");
            assertThat(alias.isAutoMatched()).isFalse();
        });
    }

    @Test
    void manualConflictDoesNotSaveAnotherProductsSkuOrCodeAlias() throws Exception {
        Product five = product(1L, "HK2010-05-5-32",
                "Рулетка 5x32мм, двусторонняя, нейлон, двойной мощный магнит, Hanskonner",
                ProductAvailability.OUT_OF_STOCK);
        Product eight = product(2L, "HK2010-05-8-32",
                "Рулетка 8x32мм, двусторонняя, нейлон, двойной мощный магнит, Hanskonner",
                ProductAvailability.OUT_OF_STOCK);
        String text = "HK2010-05-8-32 Рулетка 8x32, 1 стоп, ВЫЛЕТ ПОЛОТНА 3.6-3.8м, "
                + "МАГНИТ ДЕРЖИТ 2кг, Hanskonner";
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(794, text, "HK2010-05-5-32")));
        when(productRepository.findAll()).thenReturn(List.of(five, eight));
        when(aliasRepository.findAll()).thenReturn(List.of());

        AvailabilityImportResult result = service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(794, 2L));

        assertThat(result.manualMatches()).isEqualTo(1);
        List<ProductAvailabilityAlias> saved = savedAliases();
        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.NAME);
            assertThat(alias.getProductId()).isEqualTo(2L);
            assertThat(alias.isAutoMatched()).isFalse();
        });
        assertThat(saved).noneSatisfy(alias -> {
            assertThat(alias.getProductId()).isEqualTo(2L);
            assertThat(alias.getAliasType()).isIn(
                    AvailabilityAliasType.SKU, AvailabilityAliasType.CODE);
        });
    }

    @Test
    void manualDecisionSavesUsefulArticleCodeForFutureImports() throws Exception {
        Product generator = product(1372L, "3 08 01 045",
                "Генератор бензиновый Кратон GG-7500-EM-ATS",
                ProductAvailability.OUT_OF_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1, "Генератор бензиновый GG-7500-EM-ATS",
                        "GG-7500-EM-ATS")));
        when(productRepository.findAll()).thenReturn(List.of(generator));
        when(aliasRepository.findAll()).thenReturn(List.of());

        service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1, 1372L));

        List<ProductAvailabilityAlias> saved = savedAliases();
        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.SKU);
            assertThat(alias.getNormalizedValue()).isEqualTo("gg-7500-em-ats");
            assertThat(alias.isAutoMatched()).isFalse();
        });
        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.CODE);
            assertThat(alias.getNormalizedValue()).isEqualTo("GG7500EMATS");
            assertThat(alias.isAutoMatched()).isFalse();
        });
    }

    @Test
    void manualDecisionWithoutArticleDoesNotSaveDimensionCodeAlias() throws Exception {
        Product product = product(1L, "150", "Изолента черная 19мм",
                ProductAvailability.OUT_OF_STOCK);
        when(parser.parse(any())).thenReturn(List.of(
                new AvailabilityRow(1126, "Изолента 19мм черная", "")));
        when(productRepository.findAll()).thenReturn(List.of(product));
        when(aliasRepository.findAll()).thenReturn(List.of());

        service.importAvailability(
                new ByteArrayInputStream(new byte[]{1}), "stock.xlsx", Map.of(1126, 1L));

        List<ProductAvailabilityAlias> saved = savedAliases();
        assertThat(saved).anySatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.NAME);
            assertThat(alias.getNormalizedValue()).isEqualTo("изолента 19мм черная");
            assertThat(alias.isAutoMatched()).isFalse();
        });
        assertThat(saved).noneSatisfy(alias -> {
            assertThat(alias.getAliasType()).isEqualTo(AvailabilityAliasType.CODE);
            assertThat(alias.getNormalizedValue()).isEqualTo("19MM");
        });
    }

    private List<ProductAvailabilityAlias> savedAliases() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ProductAvailabilityAlias>> captor =
                ArgumentCaptor.forClass(Iterable.class);
        verify(aliasRepository).saveAll(captor.capture());
        List<ProductAvailabilityAlias> saved = new java.util.ArrayList<>();
        captor.getValue().forEach(saved::add);
        return saved;
    }
}
