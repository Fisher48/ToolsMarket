package ru.fisher.ToolsMarket.controller.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.fisher.ToolsMarket.models.Banner;
import ru.fisher.ToolsMarket.models.BannerPage;
import ru.fisher.ToolsMarket.models.BannerTransition;
import ru.fisher.ToolsMarket.service.BannerService;

@Controller
@RequestMapping("/admin/banners")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@RequiredArgsConstructor
public class BannerAdminController {

    private final BannerService bannerService;

    @GetMapping
    public String index(Model model) {
        model.addAttribute("banners", bannerService.findAll());
        model.addAttribute("settings", bannerService.getSettings());
        model.addAttribute("transitions", BannerTransition.values());
        return "admin/banners/index";
    }

    @GetMapping("/new")
    public String newBanner(Model model) {
        Banner banner = new Banner();
        banner.setActive(true);
        banner.setShowInHome(true);
        banner.setSortOrder(bannerService.getNextSortOrder());
        populateForm(model, banner, "/admin/banners", true, false, null);
        return "admin/banners/form";
    }

    @PostMapping
    public String create(
            @RequestParam(required = false) String eyebrow,
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String accentWord,
            @RequestParam(required = false) String subtitle,
            @RequestParam(required = false) String ctaText,
            @RequestParam(required = false) String ctaUrl,
            @RequestParam(required = false) Integer sortOrder,
            @RequestParam(defaultValue = "false") boolean showInHome,
            @RequestParam(required = false) String pageKey,
            @RequestParam(defaultValue = "false") boolean active,
            @RequestParam(value = "image", required = false) MultipartFile image,
            Model model,
            RedirectAttributes redirectAttributes) {
        Banner form = buildBanner(eyebrow, title, accentWord, subtitle,
                ctaText, ctaUrl, sortOrder, showInHome, active);
        try {
            form.setPageKey(resolvePage(pageKey));
            bannerService.create(form, image);
            redirectAttributes.addFlashAttribute("success", "Баннер создан");
            return "redirect:/admin/banners";
        } catch (IllegalArgumentException | IllegalStateException e) {
            if (form.getSortOrder() == null) {
                form.setSortOrder(bannerService.getNextSortOrder());
            }
            populateForm(model, form, "/admin/banners", true, false, e.getMessage());
            return "admin/banners/form";
        }
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable Long id, Model model) {
        Banner banner = bannerService.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Баннер не найден"));
        populateForm(model, banner, "/admin/banners/" + id, false, false, null);
        return "admin/banners/form";
    }

    @PostMapping("/{id}")
    public String update(
            @PathVariable Long id,
            @RequestParam(required = false) String eyebrow,
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String accentWord,
            @RequestParam(required = false) String subtitle,
            @RequestParam(required = false) String ctaText,
            @RequestParam(required = false) String ctaUrl,
            @RequestParam(required = false) Integer sortOrder,
            @RequestParam(defaultValue = "false") boolean showInHome,
            @RequestParam(required = false) String pageKey,
            @RequestParam(defaultValue = "false") boolean active,
            @RequestParam(value = "image", required = false) MultipartFile image,
            @RequestParam(defaultValue = "false") boolean deleteImage,
            Model model,
            RedirectAttributes redirectAttributes) {
        Banner existing = bannerService.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Баннер не найден"));

        Banner form = buildBanner(eyebrow, title, accentWord, subtitle,
                ctaText, ctaUrl, sortOrder != null ? sortOrder : existing.getSortOrder(),
                showInHome, active);
        form.setId(id);
        form.setImageUrl(existing.getImageUrl());

        try {
            form.setPageKey(resolvePage(pageKey));
            bannerService.update(id, form, image, deleteImage);
            redirectAttributes.addFlashAttribute("success", "Баннер обновлён");
            return "redirect:/admin/banners";
        } catch (IllegalArgumentException | IllegalStateException e) {
            populateForm(model, form, "/admin/banners/" + id, false, deleteImage, e.getMessage());
            return "admin/banners/form";
        }
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            bannerService.delete(id);
            redirectAttributes.addFlashAttribute("success", "Баннер удалён");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/banners";
    }

    @PostMapping("/{id}/move-up")
    public String moveUp(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        return move(id, -1, redirectAttributes);
    }

    @PostMapping("/{id}/move-down")
    public String moveDown(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        return move(id, 1, redirectAttributes);
    }

    @PostMapping("/settings")
    public String updateSettings(
            @RequestParam(defaultValue = "false") boolean autoplayEnabled,
            @RequestParam(defaultValue = "6") int intervalSeconds,
            @RequestParam(defaultValue = "SLIDE") String transition,
            @RequestParam(defaultValue = "false") boolean pauseOnHover,
            RedirectAttributes redirectAttributes) {
        try {
            bannerService.updateSettings(autoplayEnabled, intervalSeconds, transition, pauseOnHover);
            redirectAttributes.addFlashAttribute("success", "Настройки карусели сохранены");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/banners";
    }

    private String move(Long id, int direction, RedirectAttributes redirectAttributes) {
        try {
            bannerService.move(id, direction);
            redirectAttributes.addFlashAttribute("success", "Порядок баннеров обновлён");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/banners";
    }

    private Banner buildBanner(String eyebrow, String title, String accentWord, String subtitle,
                               String ctaText, String ctaUrl, Integer sortOrder,
                               boolean showInHome, boolean active) {
        Banner banner = new Banner();
        banner.setEyebrow(eyebrow);
        banner.setTitle(title);
        banner.setAccentWord(accentWord);
        banner.setSubtitle(subtitle);
        banner.setCtaText(ctaText);
        banner.setCtaUrl(ctaUrl);
        banner.setSortOrder(sortOrder);
        banner.setShowInHome(showInHome);
        banner.setActive(active);
        return banner;
    }

    private BannerPage resolvePage(String pageKey) {
        if (!StringUtils.hasText(pageKey)) {
            return null;
        }
        return BannerPage.fromKey(pageKey)
                .orElseThrow(() -> new IllegalArgumentException("Недопустимая страница баннера"));
    }

    private void populateForm(Model model, Banner banner, String formAction,
                              boolean isNew, boolean deleteImage, String error) {
        model.addAttribute("banner", banner);
        model.addAttribute("formAction", formAction);
        model.addAttribute("isNew", isNew);
        model.addAttribute("deleteImage", deleteImage);
        model.addAttribute("pages", BannerPage.values());
        model.addAttribute("hasImage", StringUtils.hasText(banner.getImageUrl()));
        if (error != null) {
            model.addAttribute("error", error);
        }
    }
}
