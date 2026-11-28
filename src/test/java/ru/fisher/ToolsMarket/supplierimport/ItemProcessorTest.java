package ru.fisher.ToolsMarket.supplierimport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.attribute.SpecNormalizer;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryNode;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryResolver;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTree;
import ru.fisher.ToolsMarket.supplierimport.excel.RowClassifier;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.price.PricePolicy;
import ru.fisher.ToolsMarket.supplierimport.source.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Обработка одной позиции на подставных сайтах и подставной БД: сеть и БД не нужны. */
class ItemProcessorTest {

    private static final String STURM_URL = "https://sturmtools.ru/catalog/molotki/x/";
    private static final String STAVR_URL = "https://stavr-tools.ru/catalog/y/";
    private static final String ROW = "1010-02-FR0600 Молоток 600г. Кованый боек Sturm!";

    private SupplierSource sturm;
    private SupplierSource stavr;
    private ProductLookup lookup;
    private ItemProcessor processor;
    private CategoryTree tree;

    private static SupplierSource source(Route route, String site) {
        SupplierSource source = mock(SupplierSource.class);
        when(source.route()).thenReturn(route);
        when(source.site()).thenReturn(site);
        return source;
    }

    private static SupplierProduct product(String site, String url, String sku, String price) {
        return new SupplierProduct(site, url, "Молоток слесарный, 600 г", sku,
                price == null ? null : new BigDecimal(price),
                List.of("Ручной инструмент", "Слесарный инструмент", "Молотки"),
                List.of(new RawSpec("Вес рабочей части (гр)", "600"), new RawSpec("Дата создания", "2017-06-28")),
                List.of("https://sturmtools.ru/upload/a.jpg", "https://sturmtools.ru/upload/b.jpg"),
                "<p>Описание</p><script>alert(1)</script>");
    }

    private static SearchHit hit(String sku, String url) {
        return new SearchHit(sku, "Молоток", url, new BigDecimal("640"));
    }

    private static ProductLookup.Existing existing(String price, String sourceUrl) {
        return new ProductLookup.Existing(15L, "1010-02-FR0600", "Молоток слесарный", new BigDecimal(price), sourceUrl);
    }

    private static ImportItem item(String rawText) {
        ImportItem item = new ImportItem();
        item.setId(1L);
        item.setJobId(1L);
        item.setRowNum(5);
        item.setRawText(rawText);
        item.setStatus(ImportItemStatus.PENDING);
        return item;
    }

    @BeforeEach
    void setUp() throws IOException {
        sturm = source(Route.STURM, "sturmtools.ru");
        stavr = source(Route.STAVR, "stavr-tools.ru");
        lookup = mock(ProductLookup.class);
        when(lookup.bySku(anyString())).thenReturn(Optional.empty());
        when(lookup.bySourceUrl(anyString())).thenReturn(Optional.empty());
        processor = new ItemProcessor(new RowClassifier(), new SupplierSources(List.of(sturm, stavr)), lookup,
                new PricePolicy(5, 5), new SpecNormalizer(), new CategoryResolver(), 1);
        tree = new CategoryTree(List.of(
                new CategoryNode(7, "Ручной инструмент", null, 0),
                new CategoryNode(106, "Слесарный инструмент", 7L, 0),
                new CategoryNode(107, "Молотки", 106L, 23)));
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of(hit("1010-02-FR0600", STURM_URL)));
    }

    // ---------- Существующий товар ----------

    @Test
    void equalOfficialPriceIsUnchanged() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", null)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.UNCHANGED);
        assertThat(item.getProductId()).isEqualTo(15L);
        assertThat(item.getSourceUrl()).isEqualTo(STURM_URL);
        assertThat(item.getOfficialPrice()).isEqualByComparingTo("640");
    }

    @Test
    void smallOfficialRaiseIsAutoUpdate() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("620.00", null)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getDecision()).isEqualTo(ImportDecision.AUTO_UPDATE);
        assertThat(item.getCurrentPrice()).isEqualByComparingTo("620");
        assertThat(item.getFinalPrice()).isEqualByComparingTo("640");
        assertThat(item.getCategoryId()).isNull();
    }

    @Test
    void priceDropNeedsApproval() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("700.00", null)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEEDS_APPROVAL);
    }

    @Test
    void knownSourceUrlSkipsSearch() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", STURM_URL)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));

        processor.process(item(ROW), tree);

        verify(sturm, never()).search(anyString());
    }

    @Test
    void brokenKnownUrlFallsBackToSearch() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", STURM_URL)));
        when(sturm.parse(STURM_URL))
                .thenThrow(new SupplierHttpException(404, false, "нет страницы"))
                .thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        verify(sturm).search("1010-02-FR0600");
        verify(lookup).clearSourceUrl(15L, STURM_URL);
    }

    @Test
    void serverErrorOnKnownUrlDoesNotClearSourceUrl() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", STURM_URL)));
        when(sturm.parse(STURM_URL))
                .thenThrow(new SupplierHttpException(500, false, "сбой сервера"))
                .thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of(hit("1010-02-FR0600", STURM_URL)));

        processor.process(item(ROW), tree);

        verify(lookup, never()).clearSourceUrl(anyLong(), anyString());
    }

    @Test
    void existingProductWithoutCardNeedsManualPrice() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", null)));
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of());
        when(stavr.search("1010-02-FR0600")).thenReturn(List.of());
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.MANUAL_PRICE);
        assertThat(item.getProductId()).isEqualTo(15L);
        assertThat(item.getFinalPrice()).isNull();
        assertThat(item.getMessage()).contains("вручную");
    }

    // ---------- Новый товар ----------

    @Test
    void newProductWithOfficialPriceGetsExistingLeafCategory() throws IOException {
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW);
        assertThat(item.getProductId()).isNull();
        assertThat(item.getCategoryId()).isEqualTo(107L);
        assertThat(item.getSku()).isEqualTo("1010-02-FR0600");
        assertThat(item.getName()).isEqualTo("Молоток слесарный, 600 г");
        assertThat(item.getBreadcrumbs()).containsExactly("Ручной инструмент", "Слесарный инструмент", "Молотки");
    }

    @Test
    void specsAreNormalizedImagesLimitedAndDescriptionSanitized() throws IOException {
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getSpecs()).containsExactly(new SpecValue("Вес рабочей части", "гр", "600"));
        assertThat(item.getImageUrls()).containsExactly("https://sturmtools.ru/upload/a.jpg");
        assertThat(item.getDescription()).contains("Описание").doesNotContain("script");
    }

    @Test
    void unknownCategoryBecomesProposal() throws IOException {
        SupplierProduct chisel = new SupplierProduct("sturmtools.ru", STURM_URL, "Зубило", "1010-02-FR0600",
                new BigDecimal("300"), List.of("Ручной инструмент", "Слесарный инструмент", "Зубила"),
                List.of(), List.of(), null);
        when(sturm.parse(STURM_URL)).thenReturn(chisel);
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getCategoryId()).isNull();
        assertThat(item.getCategoryProposal()).isEqualTo(CategoryProposal.under(106L, "Зубила"));
    }

    @Test
    void newProductWithoutPriceNeedsManualPrice() throws IOException {
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", null));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getDecision()).isEqualTo(ImportDecision.MANUAL_PRICE);
        assertThat(item.getFinalPrice()).isNull();
        assertThat(item.getMessage()).contains("не показывает цену");
    }

    @Test
    void priceFromAnotherSiteNeedsApproval() throws IOException {
        // Sturm-позиции ищутся на «чужом» сайте Stavr, если Sturm её не знает.
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of());
        when(stavr.search("1010-02-FR0600")).thenReturn(List.of(hit("1010-02-FR0600", STAVR_URL)));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getOfficialPrice()).isNull();
        assertThat(item.getMessage()).contains("неофициального сайта stavr-tools.ru");
    }

    // ---------- Сопоставление ----------

    @Test
    void ambiguousMatchNeedsApprovalAndListsCandidates() throws IOException {
        String second = "https://sturmtools.ru/catalog/molotki/z/";
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of(
                hit("1010-02-FR0600", STURM_URL), hit("1010-02-FR0600", second)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getMessage()).contains(STURM_URL).contains(second);
    }

    @Test
    void modelMatchNeedsApprovalEvenWithOfficialPrice() throws IOException {
        String row = "Верстак универсальный Stavr ST 1000, складной";
        when(stavr.search("ST 1000")).thenReturn(List.of(
                new SearchHit("S-1", "Верстак Stavr ST 1000", STAVR_URL, new BigDecimal("5000"))));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "S-1", "5000"));
        ImportItem item = item(row);

        processor.process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.STAVR);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getSku()).isEqualTo("S-1");
        assertThat(item.getMessage()).contains("по модели");
    }

    /** «Модель», вытащенная из названия, часто моделью не является — тогда позиция ищется по названию. */
    @Test
    void unsuccessfulModelSearchFallsBackToNameOnOwnSite() throws IOException {
        String row = "Верстак универсальный Stavr ST 1000, складной";
        when(stavr.search("ST 1000")).thenReturn(List.of(
                new SearchHit("S-7", "Дрель ударная STAVR SID 1000-13M", STAVR_URL, new BigDecimal("5000"))));
        when(stavr.search(row)).thenReturn(List.of(
                new SearchHit("S-9", row + " Упаковка 1 шт.", STAVR_URL, new BigDecimal("5000"))));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "S-9", "5000"));
        ImportItem item = item(row);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getSku()).isEqualTo("S-9");
        assertThat(item.getMessage()).contains("по названию");
        verify(sturm, never()).search(row);
    }

    @Test
    void rowWithSkuIsNotSearchedByName() throws IOException {
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of());
        when(stavr.search("1010-02-FR0600")).thenReturn(List.of());
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        verify(sturm, times(1)).search(anyString());
        verify(stavr, times(1)).search(anyString());
    }

    @Test
    void notFoundAnywhereWithoutExistingProduct() throws IOException {
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of());
        when(stavr.search("1010-02-FR0600")).thenReturn(List.of());
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        assertThat(item.getDecision()).isNull();
        assertThat(item.getSku()).isEqualTo("1010-02-FR0600");
    }

    @Test
    void rowWithoutSkuAndModelIsNotSearched() throws IOException {
        ImportItem item = item("Информационные услуги");

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        assertThat(item.getMessage()).contains("нет артикула и модели");
        verify(sturm, never()).search(anyString());
        verify(stavr, never()).search(anyString());
    }

    @Test
    void rowWithoutSkuAndModelIsSearchedByNameOnOwnSiteOnly() throws IOException {
        String name = "Верстак универсальный Stavr складной большой";
        when(stavr.search(name)).thenReturn(List.of(
                new SearchHit("S-9", name + " Упаковка 1 шт.", STAVR_URL, new BigDecimal("5000"))));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "S-9", "5000"));
        ImportItem item = item(name + " (10/1)");

        processor.process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.STAVR);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getSku()).isEqualTo("S-9");
        assertThat(item.getMessage()).contains("по названию");
        verify(sturm, never()).search(anyString());
    }

    @Test
    void nameThatDoesNotMatchAnyCardIsNotFound() throws IOException {
        String name = "Верстак универсальный Stavr складной большой";
        when(stavr.search(name)).thenReturn(List.of(
                new SearchHit("S-1", "Верстак универсальный Stavr складной малый", STAVR_URL, new BigDecimal("5000"))));
        ImportItem item = item(name);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        verify(stavr, never()).parse(anyString());
        verify(sturm, never()).search(anyString());
    }

    @Test
    void ownSiteIsSearchedFirst() throws IOException {
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));

        processor.process(item(ROW), tree);

        verify(stavr, never()).search(anyString());
    }

    // ---------- Ручная ссылка ----------

    @Test
    void manualUrlFillsItemAndAlwaysNeedsApproval() throws IOException {
        String cardUrl = "https://stavr-tools.ru/catalog/verstaki/st-1000/";
        when(stavr.parse(cardUrl)).thenReturn(product("stavr-tools.ru", cardUrl, "S-1000", "5000"));
        ImportItem item = item(ROW);

        processor.processFromUrl(item, tree, cardUrl);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getSku()).isEqualTo("S-1000");
        assertThat(item.getSourceUrl()).isEqualTo(cardUrl);
        assertThat(item.getFinalPrice()).isEqualByComparingTo("5000");
        assertThat(item.getMessage()).contains("указана вручную");
        verify(sturm, never()).search(anyString());
    }

    @Test
    void manualUrlKeepsExistingProductAndRecomputesPrice() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("700.00", null)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.processFromUrl(item, tree, STURM_URL);

        assertThat(item.getProductId()).isEqualTo(15L);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEEDS_APPROVAL);
        assertThat(item.getCurrentPrice()).isEqualByComparingTo("700");
    }

    @Test
    void manualUrlSamePriceStillNeedsApproval() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", null)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.processFromUrl(item, tree, STURM_URL);

        assertThat(item.getProductId()).isEqualTo(15L);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEEDS_APPROVAL);
        assertThat(ItemApplier.isApplicable(item)).isFalse();
    }

    @Test
    void manualUrlFromUnknownSiteIsRefused() {
        ImportItem item = item(ROW);

        assertThatThrownBy(() -> processor.processFromUrl(item, tree, "https://example.com/catalog/x/"))
                .isInstanceOf(ImportValidationException.class)
                .hasMessageContaining("сайта поставщика");
    }

    // ---------- Повторный импорт ----------

    /** Строка без артикула узнаётся по тексту из прошлого импорта: берётся сохранённая ссылка, поиск не нужен. */
    @Test
    void rowTextFromPreviousImportReusesSavedCardLink() throws IOException {
        String row = "Тонкогубцы Кратон Agressor Cr-V 150 мм";
        when(lookup.byRowText(row)).thenReturn(Optional.of(
                new ProductLookup.Existing(21L, "KR-150", "Тонкогубцы Кратон", new BigDecimal("450.00"), STAVR_URL)));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "KR-150", "460"));
        ImportItem item = item(row);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getProductId()).isEqualTo(21L);
        assertThat(item.getSourceUrl()).isEqualTo(STAVR_URL);
        verify(sturm, never()).search(anyString());
        verify(stavr, never()).search(anyString());
    }

    /** Короткое имя не годится для поиска, но сохранённая ссылка из прошлого импорта всё равно узнаёт товар. */
    @Test
    void shortNameFromPreviousImportReusesSavedCardLink() throws IOException {
        String row = "Напильник";
        when(lookup.byRowText(row)).thenReturn(Optional.of(
                new ProductLookup.Existing(21L, "NP-1", "Напильник", new BigDecimal("450.00"), STAVR_URL)));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "NP-1", "460"));
        ImportItem item = item(row);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getProductId()).isEqualTo(21L);
        assertThat(item.getSourceUrl()).isEqualTo(STAVR_URL);
        verify(sturm, never()).search(anyString());
        verify(stavr, never()).search(anyString());
    }

    // ---------- Ошибки сети ----------

    @Test
    void blockedSiteIsRethrown() throws IOException {
        when(sturm.search("1010-02-FR0600")).thenThrow(new SupplierHttpException(403, true, "заблокировано"));

        assertThatThrownBy(() -> processor.process(item(ROW), tree))
                .isInstanceOfSatisfying(SupplierHttpException.class, e -> assertThat(e.blocked()).isTrue());
    }

    @Test
    void networkErrorOnOwnSiteIsNotReportedAsNotFound() throws IOException {
        when(sturm.search("1010-02-FR0600")).thenThrow(new IOException("timeout"));
        when(stavr.search("1010-02-FR0600")).thenReturn(List.of());

        assertThatThrownBy(() -> processor.process(item(ROW), tree)).isInstanceOf(IOException.class);
    }

    @Test
    void failureOfSecondarySiteIsIgnoredWhenOwnSiteHasTheItem() throws IOException {
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        when(stavr.search(anyString())).thenThrow(new IOException("timeout"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
    }

    @Test
    void brokenCardLinkIsTreatedAsNotFound() throws IOException {
        when(sturm.parse(STURM_URL)).thenThrow(new SupplierHttpException(404, false, "нет страницы"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
    }

    @Test
    void reprocessingClearsPreviousResult() throws IOException {
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);
        item.setApproved(true);
        item.setMessage("старое сообщение");
        item.setCategoryProposal(CategoryProposal.under(1L, "Старая"));

        processor.process(item, tree);

        assertThat(item.isApproved()).isFalse();
        assertThat(item.getMessage()).isNull();
        assertThat(item.getCategoryProposal()).isNull();
    }
}
