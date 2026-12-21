package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.Banner;
import ru.fisher.ToolsMarket.models.BannerPage;
import ru.fisher.ToolsMarket.models.BannerSettings;
import ru.fisher.ToolsMarket.service.BannerService;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class BannerAdminControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BannerService bannerService;

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void index_ShouldRenderBannersAndSettings() throws Exception {
        Banner banner = sampleBanner(1L);
        when(bannerService.findAll()).thenReturn(List.of(banner));
        when(bannerService.getSettings()).thenReturn(BannerSettings.defaults());

        mockMvc.perform(get("/admin/banners").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/banners/index"))
                .andExpect(model().attribute("banners", List.of(banner)))
                .andExpect(model().attributeExists("settings", "transitions"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Тестовый баннер")));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "MANAGER")
    void newForm_ShouldInitializeDefaults() throws Exception {
        when(bannerService.getNextSortOrder()).thenReturn(7);

        mockMvc.perform(get("/admin/banners/new").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/banners/form"))
                .andExpect(model().attribute("isNew", true))
                .andExpect(model().attribute("formAction", "/admin/banners"))
                .andExpect(model().attribute("hasImage", false))
                .andExpect(model().attributeExists("banner", "pages"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "<textarea class=\"form-control\" id=\"title\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Enter — перенос строки.")));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_ShouldPassFieldsAndRedirect() throws Exception {
        when(bannerService.create(any(Banner.class), any())).thenAnswer(invocation -> invocation.getArgument(0));

        MockMultipartFile image = new MockMultipartFile(
                "image", "banner.webp", "image/webp", new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/admin/banners")
                        .file(image)
                        .param("eyebrow", "18 Вольт")
                        .param("title", "Новый баннер")
                        .param("accentWord", "Новый")
                        .param("subtitle", "Подзаголовок")
                        .param("ctaText", "В каталог")
                        .param("ctaUrl", "/catalog")
                        .param("sortOrder", "7")
                        .param("showInHome", "true")
                        .param("active", "true")
                        .param("pageKey", "DELIVERY")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/banners"))
                .andExpect(flash().attribute("success", "Баннер создан"));

        ArgumentCaptor<Banner> captor = ArgumentCaptor.forClass(Banner.class);
        verify(bannerService).create(captor.capture(), any());
        Banner form = captor.getValue();
        assertThat(form.getEyebrow()).isEqualTo("18 Вольт");
        assertThat(form.getTitle()).isEqualTo("Новый баннер");
        assertThat(form.getAccentWord()).isEqualTo("Новый");
        assertThat(form.getSubtitle()).isEqualTo("Подзаголовок");
        assertThat(form.getCtaText()).isEqualTo("В каталог");
        assertThat(form.getCtaUrl()).isEqualTo("/catalog");
        assertThat(form.getSortOrder()).isEqualTo(7);
        assertThat(form.isShowInHome()).isTrue();
        assertThat(form.isActive()).isTrue();
        assertThat(form.getPageKey()).isEqualTo(BannerPage.DELIVERY);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void create_WhenServiceRejects_ShouldRenderFormWithError() throws Exception {
        when(bannerService.create(any(Banner.class), any()))
                .thenThrow(new IllegalArgumentException("Заголовок обязателен"));

        mockMvc.perform(multipart("/admin/banners")
                        .param("title", "")
                        .param("sortOrder", "8")
                        .param("showInHome", "true")
                        .param("active", "true")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/banners/form"))
                .andExpect(model().attribute("error", "Заголовок обязателен"))
                .andExpect(model().attribute("isNew", true))
                .andExpect(model().attribute("formAction", "/admin/banners"));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void editForm_ShouldLoadExistingBanner() throws Exception {
        Banner banner = sampleBanner(1L);
        banner.setImageUrl("/images/banners/banner_test.webp");
        when(bannerService.findById(1L)).thenReturn(Optional.of(banner));

        mockMvc.perform(get("/admin/banners/1/edit").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/banners/form"))
                .andExpect(model().attribute("isNew", false))
                .andExpect(model().attribute("formAction", "/admin/banners/1"))
                .andExpect(model().attribute("hasImage", true))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Предпросмотр")));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void update_ShouldPassDeleteImageFlagAndRedirect() throws Exception {
        Banner banner = sampleBanner(1L);
        when(bannerService.findById(1L)).thenReturn(Optional.of(banner));
        when(bannerService.update(eq(1L), any(Banner.class), any(), eq(true))).thenReturn(banner);

        mockMvc.perform(multipart("/admin/banners/1")
                        .param("title", "Обновлённый баннер")
                        .param("sortOrder", "0")
                        .param("showInHome", "true")
                        .param("active", "true")
                        .param("deleteImage", "true")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/banners"))
                .andExpect(flash().attribute("success", "Баннер обновлён"));

        verify(bannerService).update(eq(1L), any(Banner.class), any(), eq(true));
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void deleteAndMoveEndpoints_ShouldDelegateToService() throws Exception {
        mockMvc.perform(post("/admin/banners/1/delete").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/banners"))
                .andExpect(flash().attribute("success", "Баннер удалён"));

        mockMvc.perform(post("/admin/banners/1/move-up").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/banners"));

        mockMvc.perform(post("/admin/banners/1/move-down").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/banners"));

        verify(bannerService).delete(1L);
        verify(bannerService).move(1L, -1);
        verify(bannerService).move(1L, 1);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void settings_ShouldPersistAndRedirect() throws Exception {
        mockMvc.perform(post("/admin/banners/settings")
                        .param("autoplayEnabled", "true")
                        .param("intervalSeconds", "10")
                        .param("transition", "FADE")
                        .param("pauseOnHover", "true")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/banners"))
                .andExpect(flash().attribute("success", "Настройки карусели сохранены"));

        verify(bannerService).updateSettings(true, 10, "FADE", true);
    }

    @Test
    @WithMockUser(username = "testuser", roles = "ADMIN")
    void settings_WhenInvalid_ShouldRedirectWithError() throws Exception {
        when(bannerService.updateSettings(anyBoolean(), anyInt(), anyString(), anyBoolean()))
                .thenThrow(new IllegalArgumentException("Интервал должен быть от 2 до 60 секунд"));

        mockMvc.perform(post("/admin/banners/settings")
                        .param("intervalSeconds", "1")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/banners"))
                .andExpect(flash().attribute("error", "Интервал должен быть от 2 до 60 секунд"));
    }

    private Banner sampleBanner(Long id) {
        Instant now = Instant.now();
        return Banner.builder()
                .id(id)
                .eyebrow("18 Вольт")
                .title("Тестовый баннер")
                .accentWord("баннер")
                .subtitle("Подзаголовок")
                .ctaText("В каталог")
                .ctaUrl("/catalog")
                .showInHome(true)
                .pageKey(BannerPage.DELIVERY)
                .sortOrder(0)
                .active(true)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }
}
