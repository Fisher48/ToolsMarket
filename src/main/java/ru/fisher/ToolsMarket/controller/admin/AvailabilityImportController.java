package ru.fisher.ToolsMarket.controller.admin;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import ru.fisher.ToolsMarket.dto.AvailabilityImportDraft;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.service.AvailabilityImportService;
import ru.fisher.ToolsMarket.service.CurrentUserService;
import ru.fisher.ToolsMarket.supplierimport.ImportValidationException;
import ru.fisher.ToolsMarket.supplierimport.SupplierImportService;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJob;
import ru.fisher.ToolsMarket.supplierimport.model.ImportJobStatus;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Controller
@Slf4j
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping("/admin/availability")
public class AvailabilityImportController {

    public static final String DRAFT_SESSION_KEY = "availabilityImportDraft";
    public static final String SUPPLIER_JOB_SESSION_KEY = "availabilitySupplierJobId";
    private static final String DECISION_PREFIX = "decision_";

    private final AvailabilityImportService availabilityImportService;
    private final SupplierImportService supplierImportService;
    private final CurrentUserService currentUserService;

    @GetMapping
    public String importPage(Model model, HttpSession session) {
        model.addAttribute("result", null);
        model.addAttribute("draftPresent", session.getAttribute(DRAFT_SESSION_KEY) != null);
        return "admin/availability/import";
    }

    @PostMapping("/import")
    public String handleImport(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "dryRun", defaultValue = "false") boolean dryRun,
            HttpSession session,
            Model model) {

        if (file == null || file.isEmpty()) {
            model.addAttribute("error", "Файл не выбран или пуст");
            return "admin/availability/import";
        }
        if (!isValidExcelFile(file)) {
            model.addAttribute("error", "Поддерживаются только файлы Excel (.xlsx, .xls)");
            return "admin/availability/import";
        }

        try {
            byte[] content = file.getBytes();
            if (dryRun) {
                AvailabilityImportResult result = availabilityImportService.dryRunImport(
                        new ByteArrayInputStream(content), file.getOriginalFilename());
                session.setAttribute(DRAFT_SESSION_KEY, new AvailabilityImportDraft(
                        file.getOriginalFilename(), content, Instant.now()));
                model.addAttribute("result", result);
                model.addAttribute("draftPresent", true);
            } else {
                session.removeAttribute(DRAFT_SESSION_KEY);
                AvailabilityImportResult result = availabilityImportService.importAvailability(
                        new ByteArrayInputStream(content), file.getOriginalFilename());
                model.addAttribute("result", result);
            }
        } catch (AvailabilityImportException e) {
            log.warn("Импорт наличия отклонён: {}", e.getMessage());
            model.addAttribute("error", e.getMessage());
        } catch (IOException e) {
            log.error("Ошибка чтения файла импорта наличия", e);
            model.addAttribute("error", "Не удалось прочитать файл: " + e.getMessage());
        }

        return "admin/availability/import";
    }

    @PostMapping("/import/apply")
    public String applyDraft(
            @RequestParam Map<String, String> params,
            HttpSession session,
            Model model) {
        AvailabilityImportDraft draft =
                (AvailabilityImportDraft) session.getAttribute(DRAFT_SESSION_KEY);
        if (draft == null) {
            model.addAttribute("error",
                    "Черновик импорта не найден или сессия истекла — загрузите файл заново");
            return "admin/availability/import";
        }

        Map<Integer, Long> decisions;
        try {
            decisions = parseDecisions(params);
        } catch (NumberFormatException e) {
            model.addAttribute("error", "Некорректное решение администратора");
            exposeDraftPreview(draft, model);
            return "admin/availability/import";
        }

        try {
            AvailabilityImportResult result = availabilityImportService.importAvailability(
                    new ByteArrayInputStream(draft.content()), draft.filename(), decisions);
            session.removeAttribute(DRAFT_SESSION_KEY);
            model.addAttribute("result", result);
        } catch (AvailabilityImportException e) {
            log.warn("Применение импорта наличия с решениями отклонено: {}", e.getMessage());
            model.addAttribute("error", e.getMessage());
            exposeDraftPreview(draft, model);
        } catch (IOException e) {
            log.error("Ошибка чтения черновика импорта наличия", e);
            model.addAttribute("error", "Не удалось прочитать файл: " + e.getMessage());
            exposeDraftPreview(draft, model);
        }

        return "admin/availability/import";
    }

    public record SupplierSearchRequest(String fileName, List<SupplierImportService.SourceRow> rows) {
    }

    @PostMapping("/import/supplier-search")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> searchSuppliers(
            @RequestBody SupplierSearchRequest request,
            @AuthenticationPrincipal UserDetails userDetails,
            HttpSession session) {
        try {
            if (request == null || request.rows() == null || request.rows().isEmpty()) {
                throw new ImportValidationException("Выберите хотя бы одну строку");
            }
            ImportJob activeJob = activeSessionJob(session);
            if (activeJob != null) {
                return ResponseEntity.ok(progressBody(activeJob, true));
            }
            ImportJob job = supplierImportService.createRowsJob(
                    request.fileName(), request.rows(), currentUserService.currentUserId(userDetails));
            session.setAttribute(SUPPLIER_JOB_SESSION_KEY, job.getId());
            supplierImportService.start(job.getId());
            return ResponseEntity.ok(progressBody(job, false));
        } catch (ImportValidationException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/import/supplier-search/{jobId}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> supplierSearchStatus(@PathVariable Long jobId) {
        return supplierImportService.findJob(jobId)
                .<ResponseEntity<Map<String, Object>>>map(job -> ResponseEntity.ok(progressBody(job, false)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Задание поиска не найдено")));
    }

    private ImportJob activeSessionJob(HttpSession session) {
        Object value = session.getAttribute(SUPPLIER_JOB_SESSION_KEY);
        if (!(value instanceof Number number)) {
            return null;
        }
        return supplierImportService.findJob(number.longValue())
                .filter(job -> job.getStatus() == ImportJobStatus.RUNNING)
                .orElse(null);
    }

    private Map<String, Object> progressBody(ImportJob job, boolean reused) {
        Map<ImportItemStatus, Long> counts = supplierImportService.statusCounts(job.getId());
        if (counts == null) {
            counts = Map.of();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobId", job.getId());
        body.put("status", job.getStatus().name());
        body.put("label", job.getStatus().getLabel());
        body.put("active", job.getStatus().isActive());
        body.put("total", job.getTotal());
        body.put("processed", job.getProcessed());
        body.put("pending", counts.getOrDefault(ImportItemStatus.PENDING, 0L));
        body.put("found", counts.getOrDefault(ImportItemStatus.FOUND, 0L));
        body.put("notFound", counts.getOrDefault(ImportItemStatus.NOT_FOUND, 0L));
        body.put("error", counts.getOrDefault(ImportItemStatus.ERROR, 0L));
        body.put("reused", reused);
        body.put("resultsUrl", "/admin/supplier-import/" + job.getId());
        return body;
    }

    private Map<Integer, Long> parseDecisions(Map<String, String> params) {
        Map<Integer, Long> decisions = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (!key.startsWith(DECISION_PREFIX) || value == null || value.isBlank()) {
                continue;
            }
            int rowNumber = Integer.parseInt(key.substring(DECISION_PREFIX.length()));
            long productId = Long.parseLong(value);
            decisions.put(rowNumber, productId);
        }
        return decisions;
    }

    private void exposeDraftPreview(AvailabilityImportDraft draft, Model model) {
        try {
            AvailabilityImportResult preview = availabilityImportService.dryRunImport(
                    new ByteArrayInputStream(draft.content()), draft.filename());
            model.addAttribute("result", preview);
            model.addAttribute("draftPresent", true);
        } catch (AvailabilityImportException | IOException e) {
            log.warn("Не удалось построить предпросмотр черновика импорта наличия", e);
        }
    }

    private boolean isValidExcelFile(MultipartFile file) {
        String fileName = file.getOriginalFilename();
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".xlsx") || lower.endsWith(".xls");
    }
}
