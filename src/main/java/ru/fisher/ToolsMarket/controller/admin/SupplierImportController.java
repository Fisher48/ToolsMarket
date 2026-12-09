package ru.fisher.ToolsMarket.controller.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.fisher.ToolsMarket.service.CurrentUserService;
import ru.fisher.ToolsMarket.supplierimport.ImportItemService;
import ru.fisher.ToolsMarket.supplierimport.ImportValidationException;
import ru.fisher.ToolsMarket.supplierimport.ManualExport;
import ru.fisher.ToolsMarket.supplierimport.ManualSearch;
import ru.fisher.ToolsMarket.supplierimport.SupplierImportService;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.source.SupplierSources;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** Импорт товаров из Excel-списка с поиском у поставщиков: загрузка, ход обработки, согласование, применение. */
@Slf4j
@Controller
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@RequestMapping("/admin/supplier-import")
public class SupplierImportController {

    private static final String BASE = "/admin/supplier-import";

    /** Строка таблицы: позиция и вычисленные для показа поля. */
    public record ItemRow(ImportItem item, String delta, String categoryLabel,
                          String vseinstrumentiUrl, String yandexUrl, boolean actionable, boolean linkable) {
    }

    private final SupplierImportService service;
    private final ImportItemService itemService;
    private final ManualExport manualExport;
    private final CurrentUserService currentUserService;
    private final SupplierSources sources;

    @GetMapping
    public String index(Model model) {
        model.addAttribute("jobs", service.recentJobs());
        return "admin/supplier-import/index";
    }

    @PostMapping("/upload")
    public String upload(@RequestParam("file") MultipartFile file,
                         @AuthenticationPrincipal UserDetails userDetails,
                         RedirectAttributes flash) {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (file.isEmpty() || !(name.endsWith(".xlsx") || name.endsWith(".xls"))) {
            flash.addFlashAttribute("error", "Выберите файл .xlsx или .xls");
            return "redirect:" + BASE;
        }
        try {
            ImportJob job = service.createJob(file.getOriginalFilename(), file.getInputStream(),
                    currentUserService.currentUserId(userDetails));
            service.start(job.getId());
            return "redirect:" + BASE + "/" + job.getId();
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", e.getMessage());
        } catch (IOException e) {
            log.warn("Не удалось прочитать загруженный файл", e);
            flash.addFlashAttribute("error", "Не удалось прочитать файл: " + e.getMessage());
        }
        return "redirect:" + BASE;
    }

    @GetMapping("/{id}")
    public String job(@PathVariable Long id,
                      @RequestParam(required = false) ImportDecision decision,
                      @RequestParam(required = false) ImportItemStatus status,
                      @RequestParam(required = false) Route route,
                      @RequestParam(defaultValue = "0") int page,
                      Model model) {
        ImportJob job = service.findJob(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Page<ImportItem> items = itemService.page(id, new ImportItemService.ItemFilter(decision, status, route), page);
        Map<Long, String> categoryNames = itemService.categoryNames(items.getContent().stream()
                .map(ImportItem::getCategoryId).filter(Objects::nonNull).toList());

        String filterQuery = query(decision, status, route);
        ImportItemService.JobSummary summary = itemService.summary(id);
        model.addAttribute("job", job);
        model.addAttribute("rows", items.getContent().stream().map(i -> row(i, categoryNames, job)).toList());
        model.addAttribute("page", items);
        model.addAttribute("summary", summary);
        if (!summary.proposals().isEmpty()) {
            model.addAttribute("categoryOptions", itemService.categoryOptions());
            model.addAttribute("proposalParents", itemService.proposalParentOptions());
        }
        model.addAttribute("applyTotal", itemService.foundCount(id));
        model.addAttribute("hasErrors", summary.byStatus().containsKey(ImportItemStatus.ERROR));
        model.addAttribute("fDecision", decision == null ? "" : decision.name());
        model.addAttribute("fStatus", status == null ? "" : status.name());
        model.addAttribute("fRoute", route == null ? "" : route.name());
        model.addAttribute("returnQuery", filterQuery + (filterQuery.isEmpty() ? "" : "&") + "page=" + page);
        model.addAttribute("decisions", ImportDecision.values());
        model.addAttribute("statuses", ImportItemStatus.values());
        model.addAttribute("routes", Route.values());
        model.addAttribute("supplierSites", String.join(", ", sources.siteNames()));
        return "admin/supplier-import/job";
    }

    @GetMapping("/{id}/progress")
    @ResponseBody
    public Map<String, Object> progress(@PathVariable Long id) {
        ImportJob job = service.findJob(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", job.getStatus().name());
        body.put("label", job.getStatus().getLabel());
        body.put("active", job.getStatus().isActive());
        body.put("total", job.getTotal());
        body.put("processed", job.getProcessed());
        body.put("percent", job.getTotal() == 0 ? 100 : job.getProcessed() * 100 / job.getTotal());
        // Во время применения «обработано» уже равно всего: показываем, сколько позиций реально записано в каталог.
        if (job.getStatus() == ImportJobStatus.APPLYING) {
            long applied = itemService.appliedCount(id);
            long found = itemService.foundCount(id);
            body.put("applied", applied);
            body.put("percent", found == 0 ? 100 : (int) (applied * 100 / found));
        }
        return body;
    }

    @PostMapping("/{id}/pause")
    public String pause(@PathVariable Long id, RedirectAttributes flash) {
        return act(id, flash, "Обработка поставлена на паузу", () -> {
            if (!service.pause(id)) {
                throw new ImportValidationException("Задание не выполняется");
            }
        });
    }

    @PostMapping("/{id}/resume")
    public String resume(@PathVariable Long id, RedirectAttributes flash) {
        return act(id, flash, "Обработка продолжена", () -> {
            if (!service.resume(id)) {
                throw new ImportValidationException("Продолжить можно только задание на паузе или после сбоя");
            }
        });
    }

    @PostMapping("/{id}/retry")
    public String retry(@PathVariable Long id, RedirectAttributes flash) {
        return act(id, flash, "Позиции с ошибкой поставлены на повторную обработку", () -> {
            if (service.retryErrors(id) == 0) {
                throw new ImportValidationException("Нет позиций с ошибкой");
            }
            service.startAfterRetry(id);
        });
    }

    @PostMapping("/{id}/apply")
    public String apply(@PathVariable Long id,
                        @AuthenticationPrincipal UserDetails userDetails,
                        RedirectAttributes flash) {
        Long userId = currentUserService.currentUserId(userDetails);
        return act(id, flash, "Применение запущено", () -> service.startApply(id, userId));
    }

    @PostMapping("/{id}/items/{itemId}")
    public String item(@PathVariable Long id, @PathVariable Long itemId,
                       @RequestParam String action,
                       @RequestParam(required = false) String price,
                       @RequestParam(required = false) String returnQuery,
                       RedirectAttributes flash) {
        try {
            itemService.act(id, itemId, action, price);
            flash.addFlashAttribute("message", "Строка " + itemId + ": " + actionMessage(action));
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", "Строка " + itemId + ": " + e.getMessage());
        }
        return "redirect:" + BASE + "/" + id + safeQuery(returnQuery);
    }

    /** Ручная ссылка на карточку: админ нашёл товар сам, цена и категория берутся из этой карточки. */
    @PostMapping("/{id}/items/{itemId}/source-url")
    public String sourceUrl(@PathVariable Long id, @PathVariable Long itemId,
                            @RequestParam(required = false) String url,
                            @RequestParam(required = false) String returnQuery,
                            RedirectAttributes flash) {
        try {
            itemService.linkSourceUrl(id, itemId, url);
            flash.addFlashAttribute("message", "Строка " + itemId + ": карточка привязана по ссылке");
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", "Строка " + itemId + ": " + e.getMessage());
        } catch (IOException e) {
            flash.addFlashAttribute("error", "Строка " + itemId + ": сайт не ответил, " + e.getMessage());
        }
        return "redirect:" + BASE + "/" + id + safeQuery(returnQuery);
    }

    @PostMapping("/{id}/approve-all")
    public String approveAll(@PathVariable Long id, @RequestParam ImportDecision decision, RedirectAttributes flash) {
        try {
            int count = itemService.approveAll(id, decision);
            flash.addFlashAttribute("message", "Утверждено позиций: " + count);
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + BASE + "/" + id;
    }

    @PostMapping("/{id}/recategorize")
    public String recategorize(@PathVariable Long id, RedirectAttributes flash) {
        try {
            int count = itemService.recategorize(id);
            flash.addFlashAttribute("message", "Категории подобраны заново, изменено позиций: " + count);
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + BASE + "/" + id;
    }

    /** Заменяет предложенную новую категорию существующей, чтобы не создавать лишнюю ветку каталога. */
    @PostMapping("/{id}/proposals/category")
    public String assignProposalCategory(@PathVariable Long id,
                                         @RequestParam(required = false) Long parentId,
                                         @RequestParam(required = false) String rootName,
                                         @RequestParam String name,
                                         @RequestParam(required = false) Long categoryId,
                                         RedirectAttributes flash) {
        try {
            int count = itemService.assignProposalCategory(id,
                    new CategoryProposal(parentId, name, blankToNull(rootName)), categoryId);
            flash.addFlashAttribute("message", "Выбрана наша категория, позиций: " + count);
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + BASE + "/" + id;
    }

    /** Подтверждает предложение категории: скрывает его до «Применить», при желании меняет родителя. */
    @PostMapping("/{id}/proposals/accept")
    public String acceptProposal(@PathVariable Long id,
                                 @RequestParam(required = false) Long parentId,
                                 @RequestParam(required = false) String rootName,
                                 @RequestParam String name,
                                 @RequestParam(required = false) Long targetParentId,
                                 RedirectAttributes flash) {
        try {
            int count = itemService.acceptProposal(id,
                    new CategoryProposal(parentId, name, blankToNull(rootName)), targetParentId);
            flash.addFlashAttribute("message", "Предложение категории подтверждено, позиций: " + count);
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + BASE + "/" + id;
    }

    @PostMapping("/{id}/proposals/reject")
    public String rejectProposal(@PathVariable Long id,
                                 @RequestParam(required = false) Long parentId,
                                 @RequestParam(required = false) String rootName,
                                 @RequestParam String name,
                                 RedirectAttributes flash) {
        int count = itemService.rejectProposal(id, new CategoryProposal(parentId, name, blankToNull(rootName)));
        flash.addFlashAttribute("message", "Категория отклонена, товары (" + count + ") попадут в «Прочие»");
        return "redirect:" + BASE + "/" + id;
    }

    @PostMapping("/{id}/proposals/rename")
    public String renameProposal(@PathVariable Long id,
                                 @RequestParam(required = false) Long parentId,
                                 @RequestParam(required = false) String rootName,
                                 @RequestParam String name,
                                 @RequestParam String newName,
                                 RedirectAttributes flash) {
        try {
            int count = itemService.renameProposal(id, new CategoryProposal(parentId, name, blankToNull(rootName)), newName);
            flash.addFlashAttribute("message", "Категория переименована, позиций: " + count);
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + BASE + "/" + id;
    }

    @GetMapping("/{id}/manual.xlsx")
    public ResponseEntity<byte[]> manual(@PathVariable Long id) throws IOException {
        service.findJob(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"manual-prices-" + id + ".xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(manualExport.build(id));
    }

    // ---------- Вспомогательное ----------

    /** Выполняет действие и возвращает на страницу задания с сообщением. Исключение ввода не уходит в GlobalExceptionHandler. */
    private String act(Long id, RedirectAttributes flash, String successMessage, Runnable action) {
        try {
            action.run();
            flash.addFlashAttribute("message", successMessage);
        } catch (ImportValidationException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + BASE + "/" + id;
    }

    private ItemRow row(ImportItem item, Map<Long, String> categoryNames, ImportJob job) {
        String query = ManualSearch.queryFor(item);
        boolean idle = !job.getStatus().isActive() && item.getAppliedAt() == null;
        boolean actionable = idle && item.getStatus() == ImportItemStatus.FOUND;
        boolean linkable = idle && (item.getStatus() == ImportItemStatus.NOT_FOUND
                || item.getStatus() == ImportItemStatus.ERROR
                || item.getDecision() == ImportDecision.MANUAL_PRICE);
        return new ItemRow(item, delta(item), categoryLabel(item, categoryNames),
                ManualSearch.vseinstrumenti(query), ManualSearch.yandex(query), actionable, linkable);
    }

    /** Изменение цены в процентах относительно текущей, например «+5,0 %». */
    private static String delta(ImportItem item) {
        BigDecimal current = item.getCurrentPrice();
        BigDecimal target = item.getFinalPrice();
        if (current == null || target == null || current.signum() <= 0) {
            return "";
        }
        BigDecimal percent = target.subtract(current).multiply(BigDecimal.valueOf(100))
                .divide(current, 1, RoundingMode.HALF_UP);
        return (percent.signum() > 0 ? "+" : "") + percent.toPlainString().replace('.', ',') + " %";
    }

    private static String categoryLabel(ImportItem item, Map<Long, String> names) {
        if (item.getProductId() != null) {
            return "";
        }
        if (item.getCategoryId() != null) {
            return names.getOrDefault(item.getCategoryId(), "категория №" + item.getCategoryId());
        }
        if (item.getCategoryProposal() != null) {
            return "Новая: «" + item.getCategoryProposal().name() + "»";
        }
        return item.getStatus() == ImportItemStatus.FOUND ? "Прочие" : "";
    }

    private static String query(ImportDecision decision, ImportItemStatus status, Route route) {
        List<String> parts = new ArrayList<>();
        if (decision != null) {
            parts.add("decision=" + decision.name());
        }
        if (status != null) {
            parts.add("status=" + status.name());
        }
        if (route != null) {
            parts.add("route=" + route.name());
        }
        return String.join("&", parts);
    }

    private static String actionMessage(String action) {
        return switch (action == null ? "" : action) {
            case "save" -> "цена сохранена";
            case "approve" -> "утверждена";
            case "reject" -> "отклонена";
            case "reset" -> "сброшена";
            default -> "изменения сохранены";
        };
    }

    /** Адрес возврата берём только из безопасных символов: параметры фильтра и страница. */
    private static String safeQuery(String query) {
        if (query == null || query.isBlank() || !query.matches("[A-Za-z0-9_=&]+")) {
            return "";
        }
        return "?" + query;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
