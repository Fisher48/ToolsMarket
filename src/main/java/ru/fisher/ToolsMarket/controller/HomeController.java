package ru.fisher.ToolsMarket.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import ru.fisher.ToolsMarket.dto.CategoryDTO.CategoryDto;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductListDto;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.service.BannerService;
import ru.fisher.ToolsMarket.service.CategoryService;
import ru.fisher.ToolsMarket.service.CurrentUserService;
import ru.fisher.ToolsMarket.service.ProductService;

import java.security.Principal;
import java.util.List;
import java.util.Optional;

@Controller
@RequiredArgsConstructor
public class HomeController {

    /**
     * Сколько товаров показывать в блоке «Товары со скидкой» на главной.
     */
    private static final int DISCOUNTED_PRODUCTS_LIMIT = 8;

    private final CategoryService categoryService;
    private final CurrentUserService currentUserService;
    private final ProductService productService;
    private final BannerService bannerService;

    @GetMapping("/")
    public String home(Model model, Principal principal) {
        // Используем метод для родительских категорий
        List<CategoryDto> parentCategories = categoryService.getParentCategoriesForHome();

        model.addAttribute("allCategories", parentCategories);
        model.addAttribute("categories", parentCategories);
        model.addAttribute("homeBanners", bannerService.getHomeBanners());
        model.addAttribute("bannerSettings", bannerService.getSettings());

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Optional<User> user = currentUserService.findCurrentUser(auth);
        model.addAttribute("user", user);

        boolean isAuthenticated = principal != null;
        model.addAttribute("isAuthenticated", isAuthenticated);

        if (isAuthenticated) {
            User currentUser = currentUserService.findCurrentUser(auth).orElse(null);
            model.addAttribute("currentUser", currentUser);

            // Скидки персональные: блок показываем только тем, у кого они есть
            List<ProductListDto> discounted = productService
                    .getDiscountedProducts(currentUser, DISCOUNTED_PRODUCTS_LIMIT);
            model.addAttribute("discountedProducts", discounted);
        }

        return "index";
    }
}
