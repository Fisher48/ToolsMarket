package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.dto.AvailabilityRow;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.repository.ProductRepository;

import java.io.ByteArrayInputStream;
import java.util.List;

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

    private AvailabilityImportService service;

    @BeforeEach
    void setUp() {
        service = new AvailabilityImportService(parser, new AvailabilityRowMatcher(), productRepository);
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
        assertThat(result.matchedByNameWithDetails()).isEqualTo(1);
        assertThat(result.unmatchedProducts()).isEqualTo(3);
        assertThat(result.inStockUpdated()).isEqualTo(3);
        assertThat(result.onOrderUpdated()).isEqualTo(1);
        assertThat(result.alreadyInStock()).isEqualTo(2);
        assertThat(result.alreadyOnOrder()).isEqualTo(1);
        assertThat(result.alreadyOutOfStock()).isEqualTo(1);
        assertThat(result.protectedAmbiguousProducts()).isEqualTo(2);
        assertThat(result.ambiguousRows()).containsExactly(
                new AvailabilityImportResult.AmbiguousRow(5, "Триммер", List.of(7L, 8L)));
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
}
