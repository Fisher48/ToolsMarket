package ru.fisher.ToolsMarket.controller.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.models.ProductAvailability;
import ru.fisher.ToolsMarket.service.AvailabilityImportService;
import ru.fisher.ToolsMarket.service.CurrentUserService;
import ru.fisher.ToolsMarket.supplierimport.SupplierImportService;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJob;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJobStatus;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class AvailabilityImportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AvailabilityImportService availabilityImportService;
    @MockitoBean
    private SupplierImportService supplierImportService;
    @MockitoBean
    private CurrentUserService currentUserService;

    private MockMultipartFile excelFile(String filename) {
        return new MockMultipartFile(
                "file", filename,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                new byte[]{1, 2, 3});
    }

    private AvailabilityImportResult result(boolean dryRun) {
        AvailabilityImportResult.Candidate ambiguousCandidate = new AvailabilityImportResult.Candidate(
                7L, "Триммер садовый 500 Вт", "SKU-7", ProductAvailability.IN_STOCK, "site.ru", 100);
        AvailabilityImportResult.Candidate similarCandidate = new AvailabilityImportResult.Candidate(
                8L, "Отвёртка похожая", "SKU-8", ProductAvailability.OUT_OF_STOCK, "site.ru", 85);
        return new AvailabilityImportResult(
                "stock.xlsx", dryRun, LocalDateTime.of(2026, 12, 20, 12, 0),
                2, 1, 0, 1, 0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 0, 0, 0,
                List.of(new AvailabilityImportResult.AmbiguousRow(
                        5, "Триммер 500 Вт", "ABC-5", List.of(ambiguousCandidate))),
                List.of(new AvailabilityImportResult.SimilarRow(
                        6, "Отвёртка", "", List.of(similarCandidate))),
                List.of(new AvailabilityImportResult.DuplicateRow(8, "ABC-1", "", 1L)),
                List.of(new AvailabilityImportResult.UnmatchedRow(
                        9, "Несуществующий товар", "")),
                List.of(new AvailabilityImportResult.SkippedRow(
                        10, "Фильтр масляный", "FILTER-1", "Стоп-слово")));
    }

    private static ImportJob job(long id, int total) {
        ImportJob job = new ImportJob();
        job.setId(id);
        job.setStatus(ImportJobStatus.RUNNING);
        job.setTotal(total);
        job.setProcessed(0);
        return job;
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void pageOpensForm() throws Exception {
        mockMvc.perform(get("/admin/availability").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/availability/import"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void postDryRunCallsDryRunServiceAndShowsReport() throws Exception {
        when(availabilityImportService.dryRunImport(any(InputStream.class), anyString()))
                .thenReturn(result(true));

        mockMvc.perform(multipart("/admin/availability/import")
                        .file(excelFile("stock.xlsx"))
                        .param("dryRun", "true")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/availability/import"))
                .andExpect(model().attributeExists("result"))
                .andExpect(content().string(containsString("Есть в таблице, но нет на сайте")))
                .andExpect(content().string(containsString("Похожие товары на сайте")))
                .andExpect(content().string(containsString("Пропущено фильтром")))
                .andExpect(content().string(containsString("Стоп-слово")))
                .andExpect(content().string(containsString("Выбрать все строки")))
                .andExpect(content().string(containsString("Найти у поставщиков для выбранных")));

        verify(availabilityImportService).dryRunImport(any(InputStream.class), anyString());
        verify(availabilityImportService, never()).importAvailability(any(), anyString());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void searchSuppliersCreatesBatchJobAndReturnsProgress() throws Exception {
        ImportJob job = job(77L, 2);
        when(currentUserService.currentUserId(any(UserDetails.class))).thenReturn(42L);
        when(supplierImportService.createRowsJob(
                eq("stock.xlsx"),
                eq(List.of(
                        new SupplierImportService.SourceRow(9, "Несуществующий товар", "ART-9"),
                        new SupplierImportService.SourceRow(10, "Второй товар", ""))),
                eq(42L))).thenReturn(job);
        when(supplierImportService.statusCounts(77L)).thenReturn(Map.of(ImportItemStatus.PENDING, 2L));

        mockMvc.perform(post("/admin/availability/import/supplier-search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fileName":"stock.xlsx","rows":[
                                  {"rowNumber":9,"text":"Несуществующий товар","article":"ART-9"},
                                  {"rowNumber":10,"text":"Второй товар","article":""}]}
                                """)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value(77))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.pending").value(2))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.reused").value(false))
                .andExpect(jsonPath("$.resultsUrl").value("/admin/supplier-import/77"));

        verify(supplierImportService).start(77L);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void searchSuppliersReusesRunningJobFromSession() throws Exception {
        ImportJob job = job(77L, 1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AvailabilityImportController.SUPPLIER_JOB_SESSION_KEY, 77L);
        when(supplierImportService.findJob(77L)).thenReturn(Optional.of(job));
        when(supplierImportService.statusCounts(77L)).thenReturn(Map.of(ImportItemStatus.PENDING, 1L));

        mockMvc.perform(post("/admin/availability/import/supplier-search")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fileName":"stock.xlsx","rows":[
                                  {"rowNumber":11,"text":"Другой товар","article":"ART-11"}]}
                                """)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value(77))
                .andExpect(jsonPath("$.reused").value(true));

        verify(supplierImportService, never()).createRowsJob(any(), any(), any());
        verify(supplierImportService, never()).start(any());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void searchSuppliersRejectsEmptySelection() throws Exception {
        mockMvc.perform(post("/admin/availability/import/supplier-search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fileName":"stock.xlsx","rows":[]}
                                """)
                        .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Выберите хотя бы одну строку"));

        verify(supplierImportService, never()).createRowsJob(any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void supplierSearchStatusReturnsCounts() throws Exception {
        when(supplierImportService.findJob(77L)).thenReturn(Optional.of(job(77L, 2)));
        when(supplierImportService.statusCounts(77L))
                .thenReturn(Map.of(ImportItemStatus.FOUND, 1L, ImportItemStatus.NOT_FOUND, 1L));

        mockMvc.perform(get("/admin/availability/import/supplier-search/77"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value(77))
                .andExpect(jsonPath("$.found").value(1))
                .andExpect(jsonPath("$.notFound").value(1))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.resultsUrl").value("/admin/supplier-import/77"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void postWithoutDryRunAppliesImport() throws Exception {
        when(availabilityImportService.importAvailability(any(InputStream.class), anyString()))
                .thenReturn(result(false));

        mockMvc.perform(multipart("/admin/availability/import")
                        .file(excelFile("stock.xlsx"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("result"));

        verify(availabilityImportService).importAvailability(any(InputStream.class), anyString());
        verify(availabilityImportService, never()).dryRunImport(any(), anyString());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void rejectsNonExcelFile() throws Exception {
        mockMvc.perform(multipart("/admin/availability/import")
                        .file(excelFile("stock.csv"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("error"))
                .andExpect(model().attribute("error", "Поддерживаются только файлы Excel (.xlsx, .xls)"));

        verify(availabilityImportService, never()).dryRunImport(any(), anyString());
        verify(availabilityImportService, never()).importAvailability(any(), anyString());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void showsImportExceptionMessageWithoutResult() throws Exception {
        when(availabilityImportService.dryRunImport(any(InputStream.class), anyString()))
                .thenThrow(new AvailabilityImportException("Ни одна строка не сопоставлена"));

        mockMvc.perform(multipart("/admin/availability/import")
                        .file(excelFile("stock.xlsx"))
                        .param("dryRun", "true")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("error", "Ни одна строка не сопоставлена"))
                .andExpect(model().attributeDoesNotExist("result"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void rejectsEmptyFile() throws Exception {
        MockMultipartFile empty = new MockMultipartFile("file", "stock.xlsx", null, new byte[0]);

        mockMvc.perform(multipart("/admin/availability/import")
                        .file(empty)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("error"));

        verify(availabilityImportService, never()).dryRunImport(any(), anyString());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void previewStoresDraftInSession() throws Exception {
        when(availabilityImportService.dryRunImport(any(InputStream.class), anyString()))
                .thenReturn(result(true));

        MvcResult mvcResult = mockMvc.perform(multipart("/admin/availability/import")
                        .file(excelFile("stock.xlsx"))
                        .param("dryRun", "true")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("result"))
                .andExpect(model().attribute("draftPresent", true))
                .andReturn();

        Object draft = mvcResult.getRequest().getSession()
                .getAttribute(AvailabilityImportController.DRAFT_SESSION_KEY);
        assertThat(draft).isNotNull();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void applyDraftParsesDecisionsAndClearsDraft() throws Exception {
        when(availabilityImportService.dryRunImport(any(InputStream.class), anyString()))
                .thenReturn(result(true));
        Map<Integer, Long> decisions = Map.of(5, 7L);
        when(availabilityImportService.importAvailability(
                any(InputStream.class), anyString(), eq(decisions)))
                .thenReturn(result(false));

        MvcResult preview = mockMvc.perform(multipart("/admin/availability/import")
                        .file(excelFile("stock.xlsx"))
                        .param("dryRun", "true")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) preview.getRequest().getSession();

        mockMvc.perform(post("/admin/availability/import/apply")
                        .session(session)
                        .param("decision_5", "7")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("result"));

        assertThat(session.getAttribute(AvailabilityImportController.DRAFT_SESSION_KEY)).isNull();
        verify(availabilityImportService).importAvailability(
                any(InputStream.class), anyString(), eq(decisions));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void applyWithoutDraftShowsError() throws Exception {
        mockMvc.perform(post("/admin/availability/import/apply")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("error"))
                .andExpect(model().attributeDoesNotExist("result"));

        verify(availabilityImportService, never()).importAvailability(any(), anyString(), any());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void invalidDecisionShowsErrorAndKeepsDraft() throws Exception {
        when(availabilityImportService.dryRunImport(any(InputStream.class), anyString()))
                .thenReturn(result(true));
        MvcResult preview = mockMvc.perform(multipart("/admin/availability/import")
                        .file(excelFile("stock.xlsx"))
                        .param("dryRun", "true")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) preview.getRequest().getSession();

        mockMvc.perform(post("/admin/availability/import/apply")
                        .session(session)
                        .param("decision_abc", "7")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("error", "Некорректное решение администратора"));

        assertThat(session.getAttribute(AvailabilityImportController.DRAFT_SESSION_KEY)).isNotNull();
        verify(availabilityImportService, never()).importAvailability(any(), anyString(), any());
    }
}
