package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.dto.BannerDTO.BannerSlideDto;
import ru.fisher.ToolsMarket.models.BannerPage;
import ru.fisher.ToolsMarket.models.BannerSettings;
import ru.fisher.ToolsMarket.models.BannerTransition;
import ru.fisher.ToolsMarket.service.BannerService;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class InfoPagesTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BannerService bannerService;

    @BeforeEach
    void setUp() {
        when(bannerService.getPageBanner(any())).thenReturn(Optional.empty());
        when(bannerService.getHomeBanners()).thenReturn(List.of());
        when(bannerService.getSettings()).thenReturn(BannerSettings.defaults());
    }

    @Test
    void infoPagesArePublicAndRenderFallbackWithoutBanner() throws Exception {
        assertFallbackPage("/delivery", "info/delivery", "delivery", "Доставка и оплата");
        assertFallbackPage("/warranty", "info/warranty", "warranty", "Гарантия");
        assertFallbackPage("/help", "info/help", "help", "Помощь в подборе инструмента");
        assertFallbackPage("/business", "info/business", "business", "Инструмент для организаций");
    }

    @Test
    void pageUsesBannerSlideInsteadOfFallback() throws Exception {
        BannerSlideDto slide = BannerSlideDto.builder()
                .id(10L)
                .eyebrow("18 Вольт")
                .titlePrefix("Ваш заказ ")
                .titleAccent("отправке")
                .titleSuffix(" уже рядом")
                .subtitle("Собираем, проверяем и передаём заказ в доставку.")
                .imageUrl("/img/banners/hero-delivery.webp")
                .altText("Ваш заказ отправке уже рядом")
                .build();
        when(bannerService.getPageBanner(BannerPage.DELIVERY)).thenReturn(Optional.of(slide));

        mockMvc.perform(get("/delivery").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("info/delivery"))
                .andExpect(content().string(containsString("hero-delivery.webp")))
                .andExpect(content().string(containsString("отправке")))
                .andExpect(content().string(containsString("Доставка и оплата")))
                .andExpect(content().string(not(containsString("page-hero-fallback"))));
    }

    @Test
    void pageBannerKeepsManualLineBreaks() throws Exception {
        BannerSlideDto slide = BannerSlideDto.builder()
                .id(11L)
                .titlePrefix("Первая строка\n")
                .titleAccent("Вторая")
                .titleSuffix(" строка")
                .subtitle("Абзац 1\nАбзац 2")
                .imageUrl("/img/banners/hero-help.webp")
                .altText("Первая строка Вторая строка")
                .build();
        when(bannerService.getPageBanner(BannerPage.HELP)).thenReturn(Optional.of(slide));

        mockMvc.perform(get("/help").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Первая строка\n")))
                .andExpect(content().string(containsString("Абзац 1\nАбзац 2")));
    }

    @Test
    void homeWithoutBannersRendersStaticFallback() throws Exception {
        mockMvc.perform(get("/").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("index"))
                .andExpect(content().string(containsString("/img/banners/Header_banner_1.jpg")))
                .andExpect(content().string(not(containsString("id=\"heroCarousel\""))));
    }

    @Test
    void homeWithBannersRendersCarouselAndSettings() throws Exception {
        BannerSlideDto first = BannerSlideDto.builder()
                .id(1L)
                .eyebrow("18 Вольт")
                .titlePrefix("Инструмент, который ")
                .titleAccent("не подведёт")
                .titleSuffix("")
                .subtitle("Удобство и надёжность.")
                .imageUrl("/img/banners/hero-drill-work.webp")
                .ctaText("В каталог")
                .ctaUrl("/catalog")
                .altText("Инструмент, который не подведёт")
                .build();
        BannerSlideDto second = BannerSlideDto.builder()
                .id(2L)
                .titlePrefix("Всё необходимое ")
                .titleAccent("в одном месте")
                .titleSuffix("")
                .imageUrl("/img/banners/hero-drill-case.webp")
                .altText("Всё необходимое в одном месте")
                .build();
        BannerSettings settings = BannerSettings.builder()
                .id(1L)
                .autoplayEnabled(true)
                .intervalSeconds(7)
                .transition(BannerTransition.FADE)
                .pauseOnHover(false)
                .build();
        when(bannerService.getHomeBanners()).thenReturn(List.of(first, second));
        when(bannerService.getSettings()).thenReturn(settings);

        mockMvc.perform(get("/").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("index"))
                .andExpect(content().string(containsString("id=\"heroCarousel\"")))
                .andExpect(content().string(containsString("carousel-fade")))
                .andExpect(content().string(containsString("data-autoplay=\"true\"")))
                .andExpect(content().string(containsString("data-interval=\"7000\"")))
                .andExpect(content().string(containsString("data-pause=\"false\"")))
                .andExpect(content().string(containsString("hero-drill-work.webp")))
                .andExpect(content().string(containsString("hero-drill-case.webp")))
                .andExpect(content().string(containsString("href=\"/catalog\"")))
                .andExpect(content().string(not(containsString("Header_banner_1.jpg"))));
    }

    private void assertFallbackPage(String url, String view, String pageKey, String title)
            throws Exception {
        mockMvc.perform(get(url).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name(view))
                .andExpect(model().attribute("pageKey", pageKey))
                .andExpect(content().string(containsString("/css/site.css")))
                .andExpect(content().string(containsString("bootstrap.bundle.min.js")))
                .andExpect(content().string(containsString("page-hero-fallback")))
                .andExpect(content().string(containsString(title)));
    }
}
