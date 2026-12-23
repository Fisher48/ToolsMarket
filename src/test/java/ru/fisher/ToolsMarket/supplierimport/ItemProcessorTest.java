package ru.fisher.ToolsMarket.supplierimport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.attribute.SpecNormalizer;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryNode;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryResolver;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTree;
import ru.fisher.ToolsMarket.supplierimport.excel.RowClassifier;
import ru.fisher.ToolsMarket.supplierimport.http.BlockedSources;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.price.PricePolicy;
import ru.fisher.ToolsMarket.supplierimport.source.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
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
    private static final String N1_URL = "https://numberone.tools/product/1/";
    private static final String TEH_URL =
            "https://teh-russia.ru/catalog/elektroinstrumenty/shlifmashiny/gravery_pryamoshlifovalnye_mashiny/3242/";
    private static final String ROW = "1010-02-FR0600 Молоток 600г. Кованый боек Sturm!";

    private SupplierSource sturm;
    private SupplierSource stavr;
    private SupplierNameResolver nameResolver;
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

    private static SupplierProduct bohrerProduct(String url, String sku, String name, RawSpec... specs) {
        return new SupplierProduct("b2b.bohrer.ru", url, name, sku, new BigDecimal("1000"),
                List.of("Ручной инструмент"), List.of(specs), List.of(), null);
    }

    private ItemProcessor processorFor(SupplierSource... sources) {
        return processorFor(mock(SupplierNameResolver.class), sources);
    }

    private ItemProcessor processorFor(SupplierNameResolver resolver, SupplierSource... sources) {
        return new ItemProcessor(new RowClassifier(), new SupplierSources(List.of(sources)), resolver, lookup,
                new PricePolicy(5, 5), new SpecNormalizer(), new CategoryResolver(), 1);
    }

    private static ProductLookup.Existing existing(String price, String sourceUrl) {
        return new ProductLookup.Existing(15L, "1010-02-FR0600", "Молоток слесарный", new BigDecimal(price), sourceUrl);
    }

    private static ImportItem item(String rawText) {
        return item(rawText, null, false);
    }

    private static ImportItem item(String rawText, String sourceSku, boolean sourceSkuIsModel) {
        ImportItem item = new ImportItem();
        item.setId(1L);
        item.setJobId(1L);
        item.setRowNum(5);
        item.setRawText(rawText);
        item.setSourceSku(sourceSku);
        item.setSourceSkuIsModel(sourceSkuIsModel);
        item.setStatus(ImportItemStatus.PENDING);
        return item;
    }

    @BeforeEach
    void setUp() throws IOException {
        sturm = source(Route.STURM, "sturmtools.ru");
        stavr = source(Route.STAVR, "stavr-tools.ru");
        nameResolver = mock(SupplierNameResolver.class);
        lookup = mock(ProductLookup.class);
        when(lookup.bySku(anyString())).thenReturn(Optional.empty());
        when(lookup.bySourceUrl(anyString())).thenReturn(Optional.empty());
        processor = new ItemProcessor(new RowClassifier(), new SupplierSources(List.of(sturm, stavr)), nameResolver,
                lookup, new PricePolicy(5, 5), new SpecNormalizer(), new CategoryResolver(), 1);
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
        when(sturm.search(anyString())).thenReturn(List.of());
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
    void tehProductIsFoundWithOfficialPrice() throws IOException {
        SupplierSource teh = source(Route.TEH, "teh-russia.ru");
        when(teh.search("TG250V")).thenReturn(List.of(
                new SearchHit("TG250V", "Гравер TEH TG250V", TEH_URL, new BigDecimal("9490"))));
        when(teh.parse(TEH_URL)).thenReturn(new SupplierProduct(
                "teh-russia.ru", TEH_URL, "Гравер TEH TG250V", "TG250V", new BigDecimal("9490"),
                List.of("Электроинструменты", "Шлифмашины", "Граверы (прямошлифовальные машины)"),
                List.of(new RawSpec("Мощность, Вт", "250")), List.of(), "<p>Описание</p>"));
        ImportItem item = item("TG250V Гравер TEH TG250V");

        processorFor(teh).process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.TEH);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW);
        assertThat(item.getOfficialPrice()).isEqualByComparingTo("9490");
        assertThat(item.getFinalPrice()).isEqualByComparingTo("9490");
        assertThat(item.getSourceUrl()).isEqualTo(TEH_URL);
        assertThat(item.getSourceSite()).isEqualTo("teh-russia.ru");
        assertThat(item.getSku()).isEqualTo("TG250V");
        assertThat(item.getName()).isEqualTo("Гравер TEH TG250V");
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
        assertThat(item.getMessage()).contains("вручную");
    }

    @Test
    void ownRouteDoesNotSearchOtherSites() throws IOException {
        when(sturm.search(anyString())).thenReturn(List.of());
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        verify(stavr, never()).search(anyString());
    }

    @Test
    void missingOwnPriceIsManualAndOtherSitesAreNotSearched() throws IOException {
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", null));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getFinalPrice()).isNull();
        assertThat(item.getDecision()).isEqualTo(ImportDecision.MANUAL_PRICE);
        assertThat(item.getMessage()).contains("не показывает цену");
        verify(stavr, never()).search(anyString());
    }

    @Test
    void otherRouteSearchesAllSitesAndPriceIsUnofficial() throws IOException {
        String row = "Бетономешалка ХОПЕР Б-200Ч";
        when(sturm.search("BM-200")).thenReturn(List.of(
                new SearchHit("BM-200", "Бетономешалка", STURM_URL, new BigDecimal("640"))));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "BM-200", "640"));
        ImportItem item = item(row, "BM-200", false);

        processor.process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.OTHER);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getOfficialPrice()).isNull();
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getMessage()).contains("неофициального сайта sturmtools.ru");
    }

    @Test
    void otherRouteContinuesAfterOneSiteIsBlocked() throws IOException {
        String row = "Бетономешалка ХОПЕР Б-200Ч";
        when(sturm.search("BM-200")).thenThrow(new SupplierHttpException(403, true,
                "Сайт sturmtools.ru заблокировал запрос (HTTP 403)"));
        when(stavr.search("BM-200")).thenReturn(List.of(
                new SearchHit("BM-200", "Бетономешалка", STAVR_URL, new BigDecimal("640"))));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "BM-200", "640"));
        BlockedSources blocked = new BlockedSources();
        ImportItem item = item(row, "BM-200", false);

        processor.process(item, tree, blocked);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSourceUrl()).isEqualTo(STAVR_URL);
        assertThat(blocked.isBlocked("sturmtools.ru")).isTrue();
        verify(stavr).search("BM-200");
    }

    @Test
    void blockedSiteIsNotQueriedAgainInSameRun() throws IOException {
        String row = "Бетономешалка ХОПЕР Б-200Ч";
        when(sturm.search("BM-200")).thenThrow(new SupplierHttpException(403, true,
                "Сайт sturmtools.ru заблокировал запрос (HTTP 403)"));
        when(stavr.search("BM-200")).thenReturn(List.of(
                new SearchHit("BM-200", "Бетономешалка", STAVR_URL, new BigDecimal("640"))));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "BM-200", "640"));
        BlockedSources blocked = new BlockedSources();
        ImportItem first = item(row, "BM-200", false);
        ImportItem second = item(row, "BM-200", false);
        second.setId(2L);
        second.setRowNum(6);

        processor.process(first, tree, blocked);
        processor.process(second, tree, blocked);

        assertThat(first.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(second.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        verify(sturm, times(1)).search("BM-200");
        verify(stavr, times(2)).search("BM-200");
    }

    @Test
    void blockedKnownCardFallsBackToOtherSiteWithoutClearingUrl() throws IOException {
        String row = "Бетономешалка ХОПЕР Б-200Ч";
        when(lookup.bySku("BM-200")).thenReturn(Optional.of(new ProductLookup.Existing(
                15L, "BM-200", "Бетономешалка", new BigDecimal("600"), STURM_URL)));
        when(sturm.parse(STURM_URL)).thenThrow(new SupplierHttpException(403, true,
                "Сайт sturmtools.ru заблокировал запрос (HTTP 403)"));
        when(stavr.search("BM-200")).thenReturn(List.of(
                new SearchHit("BM-200", "Бетономешалка", STAVR_URL, new BigDecimal("640"))));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "BM-200", "640"));
        BlockedSources blocked = new BlockedSources();
        ImportItem item = item(row, "BM-200", false);

        processor.process(item, tree, blocked);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSourceUrl()).isEqualTo(STAVR_URL);
        assertThat(blocked.isBlocked("sturmtools.ru")).isTrue();
        verify(lookup, never()).clearSourceUrl(anyLong(), anyString());
    }

    @Test
    void blockedSourcesWithoutResultThrowBlockedException() throws IOException {
        String row = "Бетономешалка ХОПЕР Б-200Ч";
        when(sturm.search("BM-200")).thenThrow(new SupplierHttpException(403, true,
                "Сайт sturmtools.ru заблокировал запрос (HTTP 403)"));
        when(stavr.search("BM-200")).thenReturn(List.of());
        BlockedSources blocked = new BlockedSources();
        ImportItem item = item(row, "BM-200", false);

        assertThatThrownBy(() -> processor.process(item, tree, blocked))
                .isInstanceOfSatisfying(SupplierHttpException.class, e -> {
                    assertThat(e.blocked()).isTrue();
                    assertThat(e.getMessage()).contains("Поиск на сайте пропущен");
                });
        assertThat(blocked.isBlocked("sturmtools.ru")).isTrue();
    }

    @Test
    void braitPriceIsAlwaysManualAndReserveIsNotSearched() throws IOException {
        String row = "BRAIT Вибронаконечник 1.5 м";
        String url = "https://fdbrait.ru/product/vibro";
        SupplierSource brait = source(Route.BRAIT, "fdbrait.ru");
        when(brait.search("21.06.101.069")).thenReturn(List.of(
                new SearchHit("21.06.101.069", "Вибронаконечник", url, null)));
        when(brait.parse(url)).thenReturn(new SupplierProduct("fdbrait.ru", url, "Вибронаконечник",
                "21.06.101.069", null, List.of("Виброоборудование"), List.of(), List.of(), null));
        ImportItem item = item(row, "21.06.101.069", false);

        processorFor(brait).process(item, tree);

        assertThat(item.getDecision()).isEqualTo(ImportDecision.MANUAL_PRICE);
        assertThat(item.getFinalPrice()).isNull();
        assertThat(item.getMessage()).contains("fdbrait.ru").contains("вручную");
        verify(brait, never()).search("Вибронаконечник 1.5 м");
    }

    @Test
    void repeatedColumnBUsesSiteSkuAsProductSku() throws IOException {
        String row = "Коронка C30TBF 30 мм";
        when(sturm.search("C30TBF")).thenReturn(List.of(
                new SearchHit("C30TBF-30", "Коронка C30TBF 30 мм", STURM_URL, new BigDecimal("900"))));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "C30TBF-30", "900"));
        ImportItem item = item(row, "C30TBF", true);

        processor.process(item, tree);

        assertThat(item.getSku()).isEqualTo("C30TBF-30");
        assertThat(item.getSourceSku()).isEqualTo("C30TBF");
        assertThat(item.isSourceSkuIsModel()).isTrue();
        assertThat(item.getMessage()).contains("по модели");
    }

    @Test
    void brandInColumnBDoesNotBreakSearch() throws IOException {
        String row = "HSPTC Пила цепная Sturm!";
        when(sturm.search("HSPTC")).thenReturn(List.of(
                new SearchHit("HSPTC", row, STURM_URL, new BigDecimal("640"))));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "HSPTC", "640"));
        ImportItem item = item(row, "HSPTC STURM", false);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSourceSku()).isEqualTo("HSPTC");
        verify(sturm).search("HSPTC");
        verify(sturm, never()).search("HSPTC STURM");
    }

    @Test
    void existingProductKeepsOurNameButStoresSiteName() throws IOException {
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", null)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "1010-02-FR0600", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getName()).isEqualTo("Молоток слесарный");
        assertThat(item.getSourceName()).isEqualTo("Молоток слесарный, 600 г");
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

    @Test
    void stavrColumnBModelFindsCardWithSiteSku() throws IOException {
        String row = "Лобзик 90мм, 800Вт, Stavr SJS 90-800L, БЗП патрон, 800-3000об/мин";
        when(stavr.search("SJS 90-800L")).thenReturn(List.of(
                new SearchHit("9031200146", "Лобзик STAVR SJS 90-800L", STAVR_URL, new BigDecimal("5890"))));
        when(stavr.parse(STAVR_URL)).thenReturn(product("stavr-tools.ru", STAVR_URL, "9031200146", "5890"));
        ImportItem item = item(row, "SJS 90-800L", false);

        processor.process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.STAVR);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("9031200146");
        assertThat(item.getSourceUrl()).isEqualTo(STAVR_URL);
        assertThat(item.getMessage()).contains("по модели");
        verify(sturm, never()).search(anyString());
    }

    @Test
    void numberOneSearchUsesNameWithoutBrackets() throws IOException {
        String row = "Зажим пружинный 110/40 (струбцина) №1";
        String query = "Зажим пружинный 110/40 №1";
        SupplierSource numberOne = source(Route.NUMBER_ONE, "numberone.tools");
        when(numberOne.search(query)).thenReturn(List.of(
                new SearchHit("N-1", query, N1_URL, new BigDecimal("500"))));
        when(numberOne.parse(N1_URL)).thenReturn(product("numberone.tools", N1_URL, "N-1", "500"));
        ImportItem item = item(row);

        processorFor(numberOne).process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.NUMBER_ONE);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("N-1");
        assertThat(item.getMessage()).contains("по названию");
        verify(numberOne).search(query);
        verify(numberOne, never()).search(row);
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
    void articleMissFallsBackToNameAndRequiresApproval() throws IOException {
        String name = "Молоток 600г. Кованый боек Sturm!";
        String nameUrl = "https://sturmtools.ru/catalog/molotki/name/";
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of());
        when(sturm.search(name)).thenReturn(List.of(
                new SearchHit("OTHER-SKU", name, nameUrl, new BigDecimal("640"))));
        when(sturm.parse(nameUrl)).thenReturn(product("sturmtools.ru", nameUrl, "OTHER-SKU", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getSku()).isEqualTo("OTHER-SKU");
        assertThat(item.getSourceUrl()).isEqualTo(nameUrl);
        assertThat(item.getMessage()).contains("по названию");
        verify(sturm).search("1010-02-FR0600");
        verify(sturm).search(name);
    }

    @Test
    void articleMissByNameDoesNotSilentlyUpdateExistingProduct() throws IOException {
        String name = "Молоток 600г. Кованый боек Sturm!";
        String nameUrl = "https://sturmtools.ru/catalog/molotki/name/";
        when(lookup.bySku("1010-02-FR0600")).thenReturn(Optional.of(existing("640.00", null)));
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of());
        when(sturm.search(name)).thenReturn(List.of(
                new SearchHit("OTHER-SKU", name, nameUrl, new BigDecimal("640"))));
        when(sturm.parse(nameUrl)).thenReturn(product("sturmtools.ru", nameUrl, "OTHER-SKU", "640"));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEEDS_APPROVAL);
        assertThat(item.getProductId()).isEqualTo(15L);
        assertThat(item.getMessage()).contains("по названию");
    }

    @Test
    void articleMissWithAmbiguousNameStaysNotFound() throws IOException {
        String name = "Молоток 600г. Кованый боек Sturm!";
        String second = "https://sturmtools.ru/catalog/molotki/name-2/";
        when(sturm.search("1010-02-FR0600")).thenReturn(List.of());
        when(sturm.search(name)).thenReturn(List.of(
                new SearchHit("A-1", name, STURM_URL, new BigDecimal("640")),
                new SearchHit("A-2", name, second, new BigDecimal("640"))));
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        assertThat(item.getMessage()).contains("несколько карточек");
    }

    @Test
    void hoztorgrPriceIsUnofficialEvenOnOwnRoute() throws IOException {
        String row = "Бетономешалка СИЛАЧ Б-225Ч (1000 Вт)";
        String url = "https://hoztorgr.ru/catalog/betonomeshalki/silach-b-225ch/";
        SupplierSource hoztorgr = source(Route.HOZTORG, "hoztorgr.ru");
        when(hoztorgr.search("024000")).thenReturn(List.of(
                new SearchHit("024000", "Бетономешалка СИЛАЧ Б-225Ч", url, new BigDecimal("3453"))));
        when(hoztorgr.parse(url)).thenReturn(product("hoztorgr.ru", url, "024000", "3453"));
        ImportItem item = item(row, "024000", false);

        processorFor(hoztorgr).process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.HOZTORG);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getOfficialPrice()).isNull();
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getMessage()).contains("неофициального сайта hoztorgr.ru");
    }

    @Test
    void skuIsSearchedOnlyOnOwnSite() throws IOException {
        when(sturm.search(anyString())).thenReturn(List.of());
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        verify(sturm).search("1010-02-FR0600");
        verify(sturm, times(2)).search(anyString());
        verify(stavr, never()).search(anyString());
    }

    @Test
    void notFoundOnOwnSiteWithoutExistingProduct() throws IOException {
        when(sturm.search(anyString())).thenReturn(List.of());
        ImportItem item = item(ROW);

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        assertThat(item.getDecision()).isNull();
        assertThat(item.getSku()).isEqualTo("1010-02-FR0600");
        verify(stavr, never()).search(anyString());
    }

    @Test
    void rowWithoutSkuAndModelIsNotSearched() throws IOException {
        ImportItem item = item("Услуги");

        processor.process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        assertThat(item.getMessage()).contains("нет артикула и модели");
        verify(sturm, never()).search(anyString());
        verify(stavr, never()).search(anyString());
    }

    @Test
    void otherRouteWithoutSkuIsSearchedByNameOnAllSites() throws IOException {
        String name = "Информационные услуги";
        when(sturm.search(name)).thenReturn(List.of(
                new SearchHit("INFO-1", name, STURM_URL, new BigDecimal("100"))));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "INFO-1", "100"));
        ImportItem item = item(name);

        processor.process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.OTHER);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("INFO-1");
        assertThat(item.getMessage()).contains("по названию");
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

    // ---------- BOHRER: сопоставление по характеристикам ----------

    @Test
    void bohrerByNameFallsBackToSpecsAndPrefersCrvCard() throws IOException {
        String row = "Ключ разводной Bohrer 250 мм /10\" "
                + "(30 мм макс. расстояние между губками) (сталь CrV, никелевое покры";
        String query = HitMatcher.stripPackaging(row);
        String steelTitle = "Ключ разводной Bohrer  250 мм / 10";
        String crvTitle = "Ключ разводной Bohrer 250 мм /10";
        String steelUrl = "https://b2b.bohrer.ru/catalog/klyuchi-razvodnye/26986/";
        String crvUrl = "https://b2b.bohrer.ru/catalog/klyuchi-razvodnye/26989/";
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        when(bohrer.search(query)).thenReturn(List.of(
                new SearchHit("48012125", steelTitle, steelUrl, new BigDecimal("619")),
                new SearchHit("48012225", crvTitle, crvUrl, new BigDecimal("952"))));
        when(bohrer.parse(steelUrl)).thenReturn(bohrerProduct(steelUrl, "48012125", steelTitle,
                new RawSpec("Материал корпуса", "Сталь 45"),
                new RawSpec("Максимальное раскрытие губок", "30 мм"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Материал рабочей части", "Сталь 45")));
        when(bohrer.parse(crvUrl)).thenReturn(bohrerProduct(crvUrl, "48012225", crvTitle,
                new RawSpec("Материал корпуса", "CrV"),
                new RawSpec("Покрытие", "Никелированное"),
                new RawSpec("Максимальное раскрытие губок", "30 мм"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Материал рабочей части", "CrV")));

        ImportItem item = item(row);
        processorFor(bohrer).process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("48012225");
        assertThat(item.getSourceUrl()).isEqualTo(crvUrl);
        assertThat(item.getMessage()).contains("по характеристикам");
        verify(bohrer).parse(steelUrl);
        verify(bohrer).parse(crvUrl);
    }

    @Test
    void bohrerByNameFallsBackToSpecsAndPrefersSteelCard() throws IOException {
        String row = "Ключ разводной Bohrer  250 мм / 10\" "
                + "(30 мм макс. расстояние между губками) (сталь 45) обрезиненная р";
        String query = HitMatcher.stripPackaging(row.replaceAll("\\s+", " "));
        String steelTitle = "Ключ разводной Bohrer  250 мм / 10";
        String crvTitle = "Ключ разводной Bohrer 250 мм /10";
        String steelUrl = "https://b2b.bohrer.ru/catalog/klyuchi-razvodnye/26986/";
        String crvUrl = "https://b2b.bohrer.ru/catalog/klyuchi-razvodnye/26989/";
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        when(bohrer.search(query)).thenReturn(List.of(
                new SearchHit("48012125", steelTitle, steelUrl, new BigDecimal("619")),
                new SearchHit("48012225", crvTitle, crvUrl, new BigDecimal("952"))));
        when(bohrer.parse(steelUrl)).thenReturn(bohrerProduct(steelUrl, "48012125", steelTitle,
                new RawSpec("Материал корпуса", "Сталь 45"),
                new RawSpec("Максимальное раскрытие губок", "30 мм"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Материал рабочей части", "Сталь 45")));
        when(bohrer.parse(crvUrl)).thenReturn(bohrerProduct(crvUrl, "48012225", crvTitle,
                new RawSpec("Материал корпуса", "CrV"),
                new RawSpec("Покрытие", "Никелированное"),
                new RawSpec("Максимальное раскрытие губок", "30 мм"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Материал рабочей части", "CrV")));

        ImportItem item = item(row);
        processorFor(bohrer).process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("48012125");
        assertThat(item.getSourceUrl()).isEqualTo(steelUrl);
        assertThat(item.getMessage()).contains("по характеристикам");
        verify(bohrer).parse(steelUrl);
        verify(bohrer).parse(crvUrl);
    }

    @Test
    void bohrerByNameUsesSpecsWhenRivetDiameterInTitleDiffers() throws IOException {
        String row = "Заклёпочник Bohrer 430 мм силовой (заклепки 3,2; 4,0; 4,8) "
                + "с удлиненными обрезиненными рукоятками (2";
        String query = HitMatcher.stripPackaging(row);
        String title = "Заклёпочник Bohrer 430 мм силовой (заклепки 3,4, 4,0, 4,8) "
                + "с удлиненными обрезиненными рукоятками";
        String url = "https://b2b.bohrer.ru/catalog/zaklepochniki/28169/";
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        when(bohrer.search(query)).thenReturn(List.of(
                new SearchHit("47015430", title, url, new BigDecimal("1192"))));
        when(bohrer.parse(url)).thenReturn(bohrerProduct(url, "47015430", title,
                new RawSpec("Вид инструмента", "Силовой"),
                new RawSpec("Материал корпуса", "Сталь"),
                new RawSpec("Материал / исполнение рукояти", "Обрезиненная"),
                new RawSpec("Размеры заклёпок", "3,2 мм; 4 мм; 4,8 мм")));

        ImportItem item = item(row);
        processorFor(bohrer).process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("47015430");
        assertThat(item.getSourceUrl()).isEqualTo(url);
        assertThat(item.getMessage()).contains("по характеристикам");
        verify(bohrer).parse(url);
    }

    @Test
    void bohrerByNameUsesSpecsForSegmentedBlades() throws IOException {
        String row = "Лезвия Bohrer для ножей сегментированные 18 х 0,5 мм "
                + "(сталь SK4) двойная заточка (10шт. в пластиково";
        String query = HitMatcher.stripPackaging(row);
        String title = "Лезвия Bohrer для ножей с выдвижными лезвиями 18 х 0,5 мм "
                + "(сталь SK4) двойная заточка (10шт. в пластиковой уп.)";
        String otherTitle = "Лезвия для ножей MosTek сегментированные 18 х 0,5 мм "
                + "(10шт.) (упаковка 10 шт)";
        String url = "https://b2b.bohrer.ru/catalog/noginabory-stroitelnyh-nogey/26424/";
        String otherUrl = "https://b2b.bohrer.ru/catalog/noginabory-stroitelnyh-nogey/5421018/";
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        when(bohrer.search(query)).thenReturn(List.of(
                new SearchHit("43118181", title, url, new BigDecimal("79")),
                new SearchHit("5421018", otherTitle, otherUrl, new BigDecimal("79"))));
        when(bohrer.parse(url)).thenReturn(bohrerProduct(url, "43118181", title,
                new RawSpec("Вид инструмента", "Сегментированное лезвие"),
                new RawSpec("Заточка", "Двойная"),
                new RawSpec("Материал рабочей части", "SK4"),
                new RawSpec("Толщина лезвия", "0,5 мм"),
                new RawSpec("Ширина лезвия", "18 мм")));
        when(bohrer.parse(otherUrl)).thenReturn(bohrerProduct(otherUrl, "5421018", otherTitle));

        ImportItem item = item(row);
        processorFor(bohrer).process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("43118181");
        assertThat(item.getSourceUrl()).isEqualTo(url);
        assertThat(item.getMessage()).contains("по характеристикам");
        verify(bohrer).parse(url);
        verify(bohrer).parse(otherUrl);
    }

    @Test
    void bohrerRetriesCoreQueryWithoutBracketDetails() throws IOException {
        String row = "Круг Bohrer лепестковый торцевой КЛТ1 (прям.) Мастер 125х22 мм  P60 "
                + "(прокаленный оксид алюминия) (20";
        String normalizedRow = row.replaceAll("\\s+", " ");
        String fullQuery = HitMatcher.stripPackaging(normalizedRow);
        String coreQuery = HitMatcher.coreName(normalizedRow);
        String p24Url = "https://b2b.bohrer.ru/catalog/lepestki_bohrer/26715/";
        String p40Url = "https://b2b.bohrer.ru/catalog/lepestki_bohrer/26095/";
        String p60Url = "https://b2b.bohrer.ru/catalog/lepestki_bohrer/26096/";
        String p24 = "Круг Bohrer лепестковый торцевой КЛТ1 (прям.) Мастер 125х22 мм P24 "
                + "(прокаленный оксид алюминия) Упаковка 10 шт.";
        String p40 = "Круг Bohrer лепестковый торцевой КЛТ1 (прям.) Мастер 125х22 мм  P40 "
                + "(прокаленный оксид алюминия) Упаковка 10 шт.";
        String p60 = "Круг Bohrer лепестковый торцевой КЛТ1 Мастер 125х22 мм  P60 Упаковка 10 шт.";
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        when(bohrer.search(fullQuery)).thenReturn(List.of(
                new SearchHit("51212502", p24, p24Url, new BigDecimal("1390")),
                new SearchHit("51212504", p40, p40Url, new BigDecimal("1390"))));
        when(bohrer.search(coreQuery)).thenReturn(List.of(
                new SearchHit("51212506", p60, p60Url, new BigDecimal("1390"))));
        when(bohrer.parse(p24Url)).thenReturn(bohrerProduct(p24Url, "51212502", p24,
                new RawSpec("Зернистость", "P24")));
        when(bohrer.parse(p40Url)).thenReturn(bohrerProduct(p40Url, "51212504", p40,
                new RawSpec("Зернистость", "P40")));
        when(bohrer.parse(p60Url)).thenReturn(bohrerProduct(p60Url, "51212506", p60,
                new RawSpec("Зернистость", "P60")));

        ImportItem item = item(row);
        processorFor(bohrer).process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSku()).isEqualTo("51212506");
        assertThat(item.getSourceUrl()).isEqualTo(p60Url);
        assertThat(item.getMessage()).contains("по названию").doesNotContain("по характеристикам");
        verify(bohrer).search(fullQuery);
        verify(bohrer).search(coreQuery);
        verify(bohrer).parse(p60Url);
    }

    @Test
    void bohrerSpecFallbackCachesParsedCardsBetweenQueries() throws IOException {
        String row = "Круг Bohrer лепестковый торцевой КЛТ1 Мастер 125х22 мм P60 "
                + "(прям.) (прокаленный оксид алюминия)";
        String fullQuery = HitMatcher.stripPackaging(row);
        String coreQuery = HitMatcher.coreName(row);
        String p24Url = "https://b2b.bohrer.ru/catalog/discs/p24/";
        String p40Url = "https://b2b.bohrer.ru/catalog/discs/p40/";
        String p24 = "Круг Bohrer лепестковый торцевой КЛТ1 Мастер 125х22 мм P24";
        String p40 = "Круг Bohrer лепестковый торцевой КЛТ1 Мастер 125х22 мм P40";
        List<SearchHit> hits = List.of(
                new SearchHit("P24", p24, p24Url, new BigDecimal("300")),
                new SearchHit("P40", p40, p40Url, new BigDecimal("300")));
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        when(bohrer.search(fullQuery)).thenReturn(hits);
        when(bohrer.search(coreQuery)).thenReturn(hits);
        when(bohrer.parse(p24Url)).thenReturn(bohrerProduct(p24Url, "P24", p24, new RawSpec("Зерно", "P24")));
        when(bohrer.parse(p40Url)).thenReturn(bohrerProduct(p40Url, "P40", p40, new RawSpec("Зерно", "P40")));

        ImportItem item = item(row);
        processorFor(bohrer).process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        assertThat(item.getMessage()).contains("по характеристикам");
        verify(bohrer, times(1)).parse(p24Url);
        verify(bohrer, times(1)).parse(p40Url);
    }

    @Test
    void bohrerSpecFallbackParsesAtMostEightCards() throws IOException {
        String row = "Ключ разводной Bohrer 250 мм /10";
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        List<SearchHit> hits = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String url = "https://b2b.bohrer.ru/catalog/keys/" + i + "/";
            hits.add(new SearchHit("S-" + i, row, url, new BigDecimal("900")));
            if (i < 8) {
                when(bohrer.parse(url)).thenReturn(bohrerProduct(url, "S-" + i, row,
                        new RawSpec("Материал корпуса", "Сталь 45")));
            }
        }
        when(bohrer.search(row)).thenReturn(hits);

        ImportItem item = item(row);
        processorFor(bohrer).process(item, tree);

        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.NOT_FOUND);
        verify(bohrer, times(8)).parse(anyString());
    }

    @Test
    void blockedBohrerCardDuringSpecFallbackIsRethrown() throws IOException {
        String row = "Ключ разводной Bohrer 250 мм /10 (сталь CrV)";
        String query = HitMatcher.stripPackaging(row);
        String title = "Ключ разводной Bohrer 250 мм /10";
        String first = "https://b2b.bohrer.ru/catalog/keys/1/";
        String second = "https://b2b.bohrer.ru/catalog/keys/2/";
        SupplierSource bohrer = source(Route.BOHRER, "b2b.bohrer.ru");
        when(bohrer.search(query)).thenReturn(List.of(
                new SearchHit("1", title, first, new BigDecimal("900")),
                new SearchHit("2", title, second, new BigDecimal("900"))));
        when(bohrer.parse(first)).thenThrow(new SupplierHttpException(403, true, "заблокировано"));

        assertThatThrownBy(() -> processorFor(bohrer).process(item(row), tree))
                .isInstanceOfSatisfying(SupplierHttpException.class, e -> assertThat(e.blocked()).isTrue());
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
        when(sturm.search("Молоток 600г. Кованый боек Sturm!")).thenReturn(List.of());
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

    // ---------- Hanskonner и поиск SKU по названию в фиде ----------

    @Test
    void hanskonnerNullErrorInColumnBUsesNameAndFallsBackToLocalCatalog() throws IOException {
        SupplierSource hans = source(Route.HANSKONNER, "hanskonner.ru");
        String url = "https://hanskonner.ru/?product=HSG9675";
        when(nameResolver.resolve(eq(Route.HANSKONNER), anyString()))
                .thenReturn(SupplierNameResolver.Resolution.matched("HSG9675"));
        when(sturm.search(anyString())).thenReturn(List.of());
        when(hans.search("HSG9675")).thenReturn(List.of(new SearchHit("HSG9675", "Краскопульт", url,
                new BigDecimal("6590"))));
        when(hans.parse(url)).thenReturn(new SupplierProduct("hanskonner.ru", url,
                "Краскопульт Hanskonner, 750Вт", "HSG9675", new BigDecimal("6590"),
                List.of("Электроинструмент", "Краскопульты электрические"),
                List.of(new RawSpec("Мощность, Вт", "750")), List.of(), "<p>Описание</p>"));
        ImportItem item = item("Краскопульт Hanskonner, 750Вт, 0-1200мл/мин", "#NULL!", false);

        processorFor(nameResolver, sturm, hans).process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.HANSKONNER);
        assertThat(item.getSourceSku()).isNull();
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getSourceSite()).isEqualTo("hanskonner.ru");
        assertThat(item.getSourceUrl()).isEqualTo(url);
        assertThat(item.getFinalPrice()).isEqualByComparingTo("6590");
        assertThat(item.getOfficialPrice()).isEqualByComparingTo("6590");
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getMessage()).contains("Сопоставлено по названию");
        verify(sturm).search("HSG9675");
        verify(hans).search("HSG9675");
        verify(sturm, never()).search("#NULL!");
    }

    @Test
    void hanskonnerUsesSturmtoolsFirstWhenItHasResolvedSku() throws IOException {
        SupplierSource hans = source(Route.HANSKONNER, "hanskonner.ru");
        String raw = "HSG9675 Краскопульт Hanskonner, 750Вт, 0-1200мл/мин";
        when(nameResolver.resolve(eq(Route.HANSKONNER), anyString()))
                .thenReturn(SupplierNameResolver.Resolution.matched("HSG9675"));
        when(sturm.search("HSG9675")).thenReturn(List.of(hit("HSG9675", STURM_URL)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "HSG9675", "6590"));
        ImportItem item = item(raw);

        processorFor(nameResolver, sturm, hans).process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.HANSKONNER);
        assertThat(item.getSourceSite()).isEqualTo("sturmtools.ru");
        assertThat(item.getOfficialPrice()).isEqualByComparingTo("6590");
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW);
        verify(hans, never()).search(anyString());
    }

    @Test
    void sturmtoolsCardForHanskonnerKeepsOfficialPriceWhenSourceUrlIsKnown() throws IOException {
        SupplierSource hans = source(Route.HANSKONNER, "hanskonner.ru");
        String raw = "HSG9675 Краскопульт Hanskonner, 750Вт, 0-1200мл/мин";
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "HSG9675", "6590"));
        ImportItem item = item(raw);

        processorFor(sturm, hans).processFromUrl(item, tree, STURM_URL);

        assertThat(item.getRoute()).isEqualTo(Route.HANSKONNER);
        assertThat(item.getOfficialPrice()).isEqualByComparingTo("6590");
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
    }

    @Test
    void sturmRowWithoutSkuResolvesSkuFromFeedAndSearchesSturmtools() throws IOException {
        String raw = "Щиток защитный лицевой экран прозр. полистирол ПРОМО Sturm!";
        when(nameResolver.resolve(eq(Route.STURM), anyString()))
                .thenReturn(SupplierNameResolver.Resolution.matched("FSP-12-3 RUS"));
        when(sturm.search(anyString())).thenReturn(List.of());
        when(sturm.search("FSP-12-3 RUS")).thenReturn(List.of(
                new SearchHit("FSP-12-3 RUS", "Щиток защитный", STURM_URL, new BigDecimal("423"))));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "FSP-12-3 RUS", "423"));
        ImportItem item = item(raw, "#NULL!", false);

        processor.process(item, tree);

        assertThat(item.getRoute()).isEqualTo(Route.STURM);
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.FOUND);
        assertThat(item.getFinalPrice()).isEqualByComparingTo("423");
        assertThat(item.getOfficialPrice()).isEqualByComparingTo("423");
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(item.getMessage()).contains("Сопоставлено по названию");
        verify(sturm).search("FSP-12-3 RUS");
    }

    @Test
    void resolvedSkuChecksExistingProductBeforeCreatingNew() throws IOException {
        String raw = "Краскопульт Hanskonner, 750Вт, 0-1200мл/мин";
        when(nameResolver.resolve(eq(Route.HANSKONNER), anyString()))
                .thenReturn(SupplierNameResolver.Resolution.matched("HSG9675"));
        when(lookup.bySku("HSG9675")).thenReturn(Optional.of(
                new ProductLookup.Existing(42L, "HSG9675", "Краскопульт", new BigDecimal("6590"), null)));
        when(sturm.search("HSG9675")).thenReturn(List.of(hit("HSG9675", STURM_URL)));
        when(sturm.parse(STURM_URL)).thenReturn(product("sturmtools.ru", STURM_URL, "HSG9675", "6590"));
        ImportItem item = item(raw, "#NULL!", false);

        processorFor(nameResolver, sturm).process(item, tree);

        assertThat(item.getProductId()).isEqualTo(42L);
        assertThat(item.getDecision()).isEqualTo(ImportDecision.NEEDS_APPROVAL);
        verify(lookup).bySku("HSG9675");
    }
}
