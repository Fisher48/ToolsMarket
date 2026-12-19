package ru.fisher.ToolsMarket.controller;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.service.CurrentUserService;
import ru.fisher.ToolsMarket.supplierimport.ImportItemService;
import ru.fisher.ToolsMarket.supplierimport.ImportValidationException;
import ru.fisher.ToolsMarket.supplierimport.SupplierImportService;
import ru.fisher.ToolsMarket.supplierimport.model.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class SupplierImportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SupplierImportService service;
    @MockitoBean
    private ImportItemService itemService;
    @MockitoBean
    private CurrentUserService currentUserService;

    private static ImportJob job(ImportJobStatus status) {
        ImportJob job = new ImportJob();
        job.setId(7L);
        job.setFileName("AllProducts.xlsx");
        job.setStatus(status);
        job.setTotal(10);
        job.setProcessed(4);
        return job;
    }

    private static ImportItem item(long id, ImportDecision decision) {
        ImportItem item = new ImportItem();
        item.setId(id);
        item.setJobId(7L);
        item.setRowNum((int) id);
        item.setRawText("1010-02-FR0600 Молоток 600г. Sturm!");
        item.setRoute(Route.STURM);
        item.setStatus(ImportItemStatus.FOUND);
        item.setDecision(decision);
        item.setSku("1010-02-FR0600");
        item.setName("Молоток слесарный 600 г");
        item.setSourceUrl("https://sturmtools.ru/catalog/molotki/x/");
        item.setSourceSite("sturmtools.ru");
        item.setCurrentPrice(new BigDecimal("600.00"));
        item.setProposedPrice(new BigDecimal("640.00"));
        item.setFinalPrice(new BigDecimal("640.00"));
        item.setMessage("Цена с неофициального сайта sturmtools.ru");
        return item;
    }

    private void stubJobPage(ImportJobStatus status) {
        ImportItem existing = item(1, ImportDecision.NEEDS_APPROVAL);
        existing.setProductId(15L);
        existing.setApproved(true);
        ImportItem created = item(2, ImportDecision.NEW_NEEDS_APPROVAL);
        created.setCategoryProposal(CategoryProposal.under(106L, "Зубила"));
        ImportItem manual = item(3, ImportDecision.MANUAL_PRICE);
        manual.setFinalPrice(null);
        manual.setProposedPrice(null);
        ImportItem applied = item(4, ImportDecision.AUTO_UPDATE);
        applied.setAppliedAt(java.time.Instant.now());

        when(service.findJob(7L)).thenReturn(Optional.of(job(status)));
        when(itemService.page(eq(7L), any(), eq(0)))
                .thenReturn(new PageImpl<>(List.of(existing, created, manual, applied), PageRequest.of(0, 100), 250));
        when(itemService.categoryNames(any())).thenReturn(Map.of());
        when(itemService.categoryOptions()).thenReturn(List.of(
                new ImportItemService.CategoryOption(107L, "Слесарный инструмент / Молотки")));
        when(itemService.proposalParentOptions()).thenReturn(List.of(
                new ImportItemService.CategoryOption(108L, "Слесарный инструмент / Родитель")));
        when(itemService.summary(7L)).thenReturn(new ImportItemService.JobSummary(
                Map.of(ImportItemStatus.FOUND, 4L, ImportItemStatus.ERROR, 1L, ImportItemStatus.SKIPPED, 3L),
                Map.of(ImportDecision.NEEDS_APPROVAL, 1L, ImportDecision.NEW_NEEDS_APPROVAL, 1L),
                1L,
                List.of(new ImportItemService.ProposalGroup(CategoryProposal.under(106L, "Зубила"), "Слесарный инструмент", 1,
                        List.of(new ImportItemService.ProposalItem(9, "Зубило 25 мм", new BigDecimal("100.00"))))),
                List.of(new ImportItemService.ReasonCount("Товар не найден на сайтах поставщиков", 2))));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void jobPageRenders() throws Exception {
        stubJobPage(ImportJobStatus.READY);

        mockMvc.perform(get("/admin/supplier-import/7").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/supplier-import/job"))
                .andExpect(content().string(Matchers.containsString("AllProducts.xlsx")))
                .andExpect(content().string(Matchers.containsString("Молоток слесарный 600 г")))
                .andExpect(content().string(Matchers.containsString("Нужно согласовать")))
                .andExpect(content().string(Matchers.containsString("утверждено")))
                .andExpect(content().string(Matchers.containsString("«Зубила»")))
                .andExpect(content().string(Matchers.containsString("Слесарный инструмент")))
                .andExpect(content().string(Matchers.containsString("Почему не найдено")))
                .andExpect(content().string(Matchers.containsString("Применить")))
                .andExpect(content().string(Matchers.containsString("Повторить ошибки")))
                .andExpect(content().string(Matchers.containsString("+6,7 %")))
                .andExpect(content().string(Matchers.containsString("/source-url")))
                .andExpect(content().string(Matchers.containsString("ссылка на карточку")))
                .andExpect(content().string(Matchers.containsString("/proposals/category")))
                .andExpect(content().string(Matchers.containsString("/proposals/accept")))
                .andExpect(content().string(Matchers.containsString("Слесарный инструмент / Молотки")))
                .andExpect(content().string(Matchers.containsString("Слесарный инструмент / Родитель")))
                .andExpect(content().string(Matchers.containsString("Создать внутри")))
                .andExpect(content().string(Matchers.containsString("оставить как предложено")))
                .andExpect(content().string(Matchers.containsString("В нашу категорию")))
                .andExpect(content().string(Matchers.containsString("data-bs-toggle=\"popover\"")))
                .andExpect(content().string(Matchers.containsString("Товары в новой категории")))
                .andExpect(content().string(Matchers.containsString("Зубило 25 мм")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void priceDeltaColorMatchesDirection() throws Exception {
        ImportItem up = item(1, ImportDecision.AUTO_UPDATE);
        up.setCurrentPrice(new BigDecimal("600.00"));
        up.setProposedPrice(new BigDecimal("640.00"));
        up.setFinalPrice(new BigDecimal("640.00"));
        ImportItem down = item(2, ImportDecision.AUTO_UPDATE);
        down.setCurrentPrice(new BigDecimal("600.00"));
        down.setProposedPrice(new BigDecimal("560.00"));
        down.setFinalPrice(new BigDecimal("560.00"));
        ImportItem same = item(3, ImportDecision.AUTO_UPDATE);
        same.setCurrentPrice(new BigDecimal("600.00"));
        same.setProposedPrice(new BigDecimal("600.00"));
        same.setFinalPrice(new BigDecimal("600.00"));

        when(service.findJob(7L)).thenReturn(Optional.of(job(ImportJobStatus.READY)));
        when(itemService.page(eq(7L), any(), eq(0)))
                .thenReturn(new PageImpl<>(List.of(up, down, same), PageRequest.of(0, 100), 3));
        when(itemService.categoryNames(any())).thenReturn(Map.of());
        when(itemService.categoryOptions()).thenReturn(List.of());
        when(itemService.proposalParentOptions()).thenReturn(List.of());
        when(itemService.summary(7L)).thenReturn(new ImportItemService.JobSummary(
                Map.of(ImportItemStatus.FOUND, 3L), Map.of(ImportDecision.AUTO_UPDATE, 3L), 0L,
                List.of(), List.of()));

        mockMvc.perform(get("/admin/supplier-import/7").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("class=\"small text-success\">+6,7 %")))
                .andExpect(content().string(Matchers.containsString("class=\"small text-danger\">-6,7 %")))
                .andExpect(content().string(Matchers.containsString("class=\"small text-muted\">0,0 %")));
    }

    /**
     * Сырое Thymeleaf-выражение вида @{...} в action содержит "{", "}", "@",
     * которые Tomcat отбивает 400 ещё до Spring. Проверяем, что рендер чистый.
     */
    @Test
    @WithMockUser(roles = "ADMIN")
    void jobPageRendersOnlyCleanFormActions() throws Exception {
        stubJobPage(ImportJobStatus.READY);

        String html = mockMvc.perform(get("/admin/supplier-import/7").with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("action=\"([^\"]*)\"").matcher(html);
        java.util.List<String> actions = new java.util.ArrayList<>();
        while (m.find()) {
            actions.add(m.group(1));
        }

        org.junit.jupiter.api.Assertions.assertFalse(actions.isEmpty(), "на странице нет форм с action");
        for (String action : actions) {
            org.junit.jupiter.api.Assertions.assertFalse(
                    action.matches(".*[{}@%|\\\\^<>\\s].*"),
                    "action содержит символ, который Tomcat отбивает 400: " + action);
            if (action.startsWith("/admin/supplier-import/")) {
                org.junit.jupiter.api.Assertions.assertTrue(
                        action.matches("/admin/supplier-import/\\d+(/.*)?"),
                        "некорректный action: " + action);
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(
                actions.stream().anyMatch(a -> a.matches(".*/items/\\d+$")),
                "нет формы действия над позицией");
        org.junit.jupiter.api.Assertions.assertTrue(
                actions.stream().anyMatch(a -> a.endsWith("/approve-all")),
                "нет формы массового утверждения");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void jobPageAllowsManualLinkForErrorItem() throws Exception {
        ImportItem error = item(5, null);
        error.setStatus(ImportItemStatus.ERROR);
        error.setDecision(null);
        error.setSourceUrl(null);
        error.setSourceSite(null);
        when(service.findJob(7L)).thenReturn(Optional.of(job(ImportJobStatus.READY)));
        when(itemService.page(eq(7L), any(), eq(0)))
                .thenReturn(new PageImpl<>(List.of(error), PageRequest.of(0, 100), 1));
        when(itemService.categoryNames(any())).thenReturn(Map.of());
        when(itemService.summary(7L)).thenReturn(new ImportItemService.JobSummary(
                Map.of(ImportItemStatus.ERROR, 1L), Map.of(), 0L, List.of(), List.of()));

        mockMvc.perform(get("/admin/supplier-import/7").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("/source-url")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void jobPageWhileRunningHidesApplyAndRowActions() throws Exception {
        stubJobPage(ImportJobStatus.RUNNING);

        mockMvc.perform(get("/admin/supplier-import/7").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("Пауза")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("name=\"price\""))))
                .andExpect(content().string(Matchers.not(Matchers.containsString("Утвердить все"))));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void unknownJobIsNotFound() throws Exception {
        when(service.findJob(99L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/admin/supplier-import/99").with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void indexRendersJobs() throws Exception {
        when(service.recentJobs()).thenReturn(List.of(job(ImportJobStatus.PAUSED)));

        mockMvc.perform(get("/admin/supplier-import").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/supplier-import/index"))
                .andExpect(content().string(Matchers.containsString("AllProducts.xlsx")))
                .andExpect(content().string(Matchers.containsString("4 / 10")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void progressReturnsJson() throws Exception {
        when(service.findJob(7L)).thenReturn(Optional.of(job(ImportJobStatus.RUNNING)));

        mockMvc.perform(get("/admin/supplier-import/7/progress"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.percent").value(40))
                .andExpect(jsonPath("$.processed").value(4));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void progressDuringApplyingShowsAppliedItems() throws Exception {
        when(service.findJob(7L)).thenReturn(Optional.of(job(ImportJobStatus.APPLYING)));
        when(itemService.appliedCount(7L)).thenReturn(3L);
        when(itemService.foundCount(7L)).thenReturn(12L);

        mockMvc.perform(get("/admin/supplier-import/7/progress"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLYING"))
                .andExpect(jsonPath("$.applied").value(3))
                .andExpect(jsonPath("$.percent").value(25));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void validationErrorOnItemActionRedirectsBackWithMessage() throws Exception {
        doThrow(new ImportValidationException("Укажите цену перед утверждением"))
                .when(itemService).act(eq(7L), eq(3L), eq("approve"), any());

        mockMvc.perform(post("/admin/supplier-import/7/items/3")
                        .param("action", "approve")
                        .param("returnQuery", "decision=MANUAL_PRICE&page=1")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7?decision=MANUAL_PRICE&page=1"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void successfulItemActionShowsMessage() throws Exception {
        mockMvc.perform(post("/admin/supplier-import/7/items/3")
                        .param("action", "approve")
                        .param("returnQuery", "decision=NEEDS_APPROVAL&page=0")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7?decision=NEEDS_APPROVAL&page=0"))
                .andExpect(flash().attribute("message", Matchers.containsString("утверждена")));

        verify(itemService).act(7L, 3L, "approve", null);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void missingItemActionRedirectsBackWithMessageInsteadOfServerError() throws Exception {
        mockMvc.perform(post("/admin/supplier-import/7/items/3")
                        .param("returnQuery", "page=0")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7?page=0"))
                .andExpect(flash().attributeExists("error"));

        verifyNoInteractions(itemService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void manualUrlActionPassesUrlAndRedirectsBack() throws Exception {
        mockMvc.perform(post("/admin/supplier-import/7/items/3/source-url")
                        .param("url", "https://stavr-tools.ru/catalog/y/")
                        .param("returnQuery", "status=NOT_FOUND&page=1")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7?status=NOT_FOUND&page=1"))
                .andExpect(flash().attributeExists("message"));

        verify(itemService).linkSourceUrl(7L, 3L, "https://stavr-tools.ru/catalog/y/");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void manualUrlValidationErrorRedirectsBackWithMessage() throws Exception {
        doThrow(new ImportValidationException("Укажите ссылку на карточку товара"))
                .when(itemService).linkSourceUrl(eq(7L), eq(3L), eq(""));

        mockMvc.perform(post("/admin/supplier-import/7/items/3/source-url")
                        .param("url", "")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void unsafeReturnQueryIsIgnored() throws Exception {
        mockMvc.perform(post("/admin/supplier-import/7/items/3")
                        .param("action", "save")
                        .param("returnQuery", "//evil.example/")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void applyOnWrongStateShowsErrorInsteadOfRedirectingToOrders() throws Exception {
        doThrow(new ImportValidationException("Применить можно только после окончания обработки"))
                .when(service).startApply(eq(7L), any());

        mockMvc.perform(post("/admin/supplier-import/7/apply").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void recategorizeRedirectsWithCount() throws Exception {
        when(itemService.recategorize(7L)).thenReturn(3);

        mockMvc.perform(post("/admin/supplier-import/7/recategorize").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7"))
                .andExpect(flash().attribute("message", Matchers.containsString("3")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void assignProposalCategoryPassesSelectionAndRedirects() throws Exception {
        CategoryProposal proposal = CategoryProposal.under(106L, "Зубила");
        when(itemService.assignProposalCategory(7L, proposal, 107L)).thenReturn(2);

        mockMvc.perform(post("/admin/supplier-import/7/proposals/category")
                        .param("parentId", "106")
                        .param("name", "Зубила")
                        .param("categoryId", "107")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7"))
                .andExpect(flash().attribute("message", Matchers.containsString("2")));

        verify(itemService).assignProposalCategory(7L, proposal, 107L);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void acceptProposalPassesParentAndRedirects() throws Exception {
        CategoryProposal proposal = CategoryProposal.under(106L, "Зубила");
        when(itemService.acceptProposal(7L, proposal, 108L)).thenReturn(2);

        mockMvc.perform(post("/admin/supplier-import/7/proposals/accept")
                        .param("parentId", "106")
                        .param("name", "Зубила")
                        .param("targetParentId", "108")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7"))
                .andExpect(flash().attribute("message", Matchers.containsString("2")));

        verify(itemService).acceptProposal(7L, proposal, 108L);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void assignProposalCategoryShowsValidationError() throws Exception {
        when(itemService.assignProposalCategory(eq(7L), any(), eq(107L)))
                .thenThrow(new ImportValidationException("В выбранную категорию нельзя положить товар"));

        mockMvc.perform(post("/admin/supplier-import/7/proposals/category")
                        .param("name", "Зубила")
                        .param("categoryId", "107")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import/7"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void wrongFileTypeIsRejectedBeforeCreatingJob() throws Exception {
        org.springframework.mock.web.MockMultipartFile file = new MockMultipartFile(
                "file", "list.txt", "text/plain", "abc".getBytes());

        mockMvc.perform(MockMvcRequestBuilders.multipart("/admin/supplier-import/upload")
                        .file(file).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/supplier-import"))
                .andExpect(flash().attributeExists("error"));
    }
}
