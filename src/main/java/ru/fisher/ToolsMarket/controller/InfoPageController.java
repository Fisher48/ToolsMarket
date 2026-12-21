package ru.fisher.ToolsMarket.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import ru.fisher.ToolsMarket.models.BannerPage;
import ru.fisher.ToolsMarket.service.BannerService;
import ru.fisher.ToolsMarket.service.CurrentUserService;

@Controller
@RequiredArgsConstructor
public class InfoPageController {

    private final CurrentUserService currentUserService;
    private final BannerService bannerService;

    @ModelAttribute
    public void addCurrentUser(Model model,
                               @AuthenticationPrincipal UserDetails userDetails) {
        currentUserService.findCurrentUser(userDetails)
                .ifPresent(user -> model.addAttribute("currentUser", user));
    }

    @GetMapping("/delivery")
    public String delivery(Model model) {
        return renderPage(model, BannerPage.DELIVERY, "info/delivery");
    }

    @GetMapping("/warranty")
    public String warranty(Model model) {
        return renderPage(model, BannerPage.WARRANTY, "info/warranty");
    }

    @GetMapping("/help")
    public String help(Model model) {
        return renderPage(model, BannerPage.HELP, "info/help");
    }

    @GetMapping("/business")
    public String business(Model model) {
        return renderPage(model, BannerPage.BUSINESS, "info/business");
    }

    private String renderPage(Model model, BannerPage page, String view) {
        model.addAttribute("pageBanner", bannerService.getPageBanner(page).orElse(null));
        model.addAttribute("pageKey", page.getKey());
        return view;
    }
}
