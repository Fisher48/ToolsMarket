package ru.fisher.ToolsMarket.controller.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.service.AvailabilityImportService;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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

    private MockMultipartFile excelFile(String filename) {
        return new MockMultipartFile(
                "file", filename,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                new byte[]{1, 2, 3});
    }

    private AvailabilityImportResult result(boolean dryRun) {
        return new AvailabilityImportResult(
                "stock.xlsx", dryRun, LocalDateTime.of(2026, 12, 20, 12, 0),
                1, 1, 1, 0, 0, 0, 1, 0, 0, 0, 0, 0,
                List.of(), List.of(), List.of());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void pageOpensForm() throws Exception {
        mockMvc.perform(get("/admin/availability").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/availability/import"))
                .andExpect(model().attributeExists("dryRun"))
                .andExpect(model().attribute("dryRun", true));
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
                .andExpect(model().attribute("dryRun", true))
                .andExpect(model().attributeExists("result"));

        verify(availabilityImportService).dryRunImport(any(InputStream.class), anyString());
        verify(availabilityImportService, never()).importAvailability(any(), anyString());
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
                .andExpect(model().attribute("dryRun", false))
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
}
