package ru.fisher.ToolsMarket.controller.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import ru.fisher.ToolsMarket.dto.AvailabilityImportResult;
import ru.fisher.ToolsMarket.exceptions.AvailabilityImportException;
import ru.fisher.ToolsMarket.service.AvailabilityImportService;

import java.io.IOException;
import java.util.Locale;

@Controller
@Slf4j
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping("/admin/availability")
public class AvailabilityImportController {

    private final AvailabilityImportService availabilityImportService;

    @GetMapping
    public String importPage(Model model) {
        model.addAttribute("result", null);
        model.addAttribute("dryRun", true);
        return "admin/availability/import";
    }

    @PostMapping("/import")
    public String handleImport(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "dryRun", defaultValue = "false") boolean dryRun,
            Model model) {
        model.addAttribute("dryRun", dryRun);

        if (file == null || file.isEmpty()) {
            model.addAttribute("error", "Файл не выбран или пуст");
            return "admin/availability/import";
        }
        if (!isValidExcelFile(file)) {
            model.addAttribute("error", "Поддерживаются только файлы Excel (.xlsx, .xls)");
            return "admin/availability/import";
        }

        try {
            AvailabilityImportResult result = dryRun
                    ? availabilityImportService.dryRunImport(
                            file.getInputStream(), file.getOriginalFilename())
                    : availabilityImportService.importAvailability(
                            file.getInputStream(), file.getOriginalFilename());
            model.addAttribute("result", result);
        } catch (AvailabilityImportException e) {
            log.warn("Импорт наличия отклонён: {}", e.getMessage());
            model.addAttribute("error", e.getMessage());
        } catch (IOException e) {
            log.error("Ошибка чтения файла импорта наличия", e);
            model.addAttribute("error", "Не удалось прочитать файл: " + e.getMessage());
        }

        return "admin/availability/import";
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
