package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.dto.BannerDTO.BannerSlideDto;
import ru.fisher.ToolsMarket.models.Banner;
import ru.fisher.ToolsMarket.models.BannerPage;
import ru.fisher.ToolsMarket.models.BannerSettings;
import ru.fisher.ToolsMarket.models.BannerTransition;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
@ContextConfiguration(initializers = PostgresTestConfig.class)
class BannerServiceTest {

    @Autowired
    private BannerService bannerService;

    @Test
    void homeBannersFilterByFlagsAndKeepSortOrder() {
        Banner first = bannerService.create(banner("Первый тестовый баннер", 100)
                .showInHome(true).active(true).build(), null);
        Banner second = bannerService.create(banner("Второй тестовый баннер", 101)
                .showInHome(true).active(true).build(), null);
        Banner inactive = bannerService.create(banner("Скрытый тестовый баннер", 102)
                .showInHome(true).active(false).build(), null);
        Banner notHome = bannerService.create(banner("Не для главной", 103)
                .showInHome(false).active(true).build(), null);

        List<Long> ids = bannerService.getHomeBanners().stream()
                .map(BannerSlideDto::getId)
                .toList();

        assertThat(ids).containsSubsequence(first.getId(), second.getId());
        assertThat(ids).doesNotContain(inactive.getId(), notHome.getId());
    }

    @Test
    void pageBannerPicksFirstActiveBannerBySortOrder() {
        Banner later = bannerService.create(banner("Поздний баннер гарантии", 50)
                .pageKey(BannerPage.WARRANTY).active(true).build(), null);
        Banner early = bannerService.create(banner("Ранний баннер гарантии", 0)
                .pageKey(BannerPage.WARRANTY).active(true).build(), null);
        Banner inactive = bannerService.create(banner("Скрытый баннер гарантии", 0)
                .pageKey(BannerPage.WARRANTY).active(false).build(), null);

        BannerSlideDto slide = bannerService.getPageBanner(BannerPage.WARRANTY).orElseThrow();

        assertThat(slide.getId()).isEqualTo(early.getId());
        assertThat(slide.getId()).isNotIn(later.getId(), inactive.getId());
    }

    @Test
    void slideSplitsAccentWordCaseInsensitivelyAndKeepsCta() {
        Banner created = bannerService.create(banner("Надёжный ИНСТРУМЕНТ для работы", 200)
                .accentWord("инструмент")
                .eyebrow("18 Вольт")
                .subtitle("Подзаголовок")
                .ctaText("В каталог")
                .ctaUrl("/catalog")
                .showInHome(true)
                .active(true)
                .build(), null);

        BannerSlideDto slide = bannerService.getHomeBanners().stream()
                .filter(item -> created.getId().equals(item.getId()))
                .findFirst()
                .orElseThrow();

        assertThat(slide.getTitlePrefix()).isEqualTo("Надёжный ");
        assertThat(slide.getTitleAccent()).isEqualTo("ИНСТРУМЕНТ");
        assertThat(slide.getTitleSuffix()).isEqualTo(" для работы");
        assertThat(slide.getCtaText()).isEqualTo("В каталог");
        assertThat(slide.getCtaUrl()).isEqualTo("/catalog");
        assertThat(slide.getAltText()).isEqualTo("Надёжный ИНСТРУМЕНТ для работы");
    }

    @Test
    void multilineTitleAndSubtitlePreserveManualLineBreaks() {
        Banner created = bannerService.create(banner("Первая строка\r\nВторая строка", 250)
                .accentWord("Вторая")
                .subtitle("Абзац 1\r\nАбзац 2")
                .showInHome(true)
                .active(true)
                .build(), null);

        BannerSlideDto slide = bannerService.getHomeBanners().stream()
                .filter(item -> created.getId().equals(item.getId()))
                .findFirst()
                .orElseThrow();

        assertThat(slide.getTitlePrefix()).isEqualTo("Первая строка\n");
        assertThat(slide.getTitleAccent()).isEqualTo("Вторая");
        assertThat(slide.getTitleSuffix()).isEqualTo(" строка");
        assertThat(slide.getSubtitle()).isEqualTo("Абзац 1\nАбзац 2");
        assertThat(slide.getAltText()).isEqualTo("Первая строка Вторая строка");
    }

    @Test
    void createRejectsAccentWordMissingFromTitle() {
        Banner form = banner("Инструмент для дома", 0)
                .accentWord("дрель")
                .showInHome(true)
                .active(true)
                .build();

        assertThatThrownBy(() -> bannerService.create(form, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Слово-акцент");
    }

    @Test
    void createRejectsBlankTitle() {
        Banner form = banner("   ", 0).showInHome(true).active(true).build();

        assertThatThrownBy(() -> bannerService.create(form, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Заголовок");
    }

    @Test
    void createRejectsCtaTextWithoutUrl() {
        Banner form = banner("Инструмент", 0)
                .ctaText("В каталог")
                .showInHome(true)
                .active(true)
                .build();

        assertThatThrownBy(() -> bannerService.create(form, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("и текст, и ссылку");
    }

    @Test
    void createRejectsUnsafeCtaUrl() {
        Banner form = banner("Инструмент", 0)
                .ctaText("Купить")
                .ctaUrl("javascript:alert(1)")
                .showInHome(true)
                .active(true)
                .build();

        assertThatThrownBy(() -> bannerService.create(form, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ссылка кнопки");
    }

    @Test
    void createRejectsProtocolRelativeCtaUrl() {
        Banner form = banner("Инструмент", 0)
                .ctaText("Купить")
                .ctaUrl("//evil.example/path")
                .showInHome(true)
                .active(true)
                .build();

        assertThatThrownBy(() -> bannerService.create(form, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Ссылка кнопки");
    }

    @Test
    void moveReordersCreatedBanners() {
        Banner first = bannerService.create(banner("Баннер A", 300)
                .showInHome(true).active(true).build(), null);
        Banner second = bannerService.create(banner("Баннер B", 301)
                .showInHome(true).active(true).build(), null);
        Banner third = bannerService.create(banner("Баннер C", 302)
                .showInHome(true).active(true).build(), null);

        bannerService.move(third.getId(), -1);

        List<Long> createdIds = List.of(first.getId(), second.getId(), third.getId());
        List<Long> orderedIds = bannerService.getHomeBanners().stream()
                .map(BannerSlideDto::getId)
                .filter(createdIds::contains)
                .toList();
        assertThat(orderedIds).containsExactly(first.getId(), third.getId(), second.getId());
    }

    @Test
    void deleteRemovesBanner() {
        Banner created = bannerService.create(banner("Удаляемый баннер", 400)
                .showInHome(true).active(true).build(), null);

        bannerService.delete(created.getId());

        assertThat(bannerService.findById(created.getId())).isEmpty();
    }

    @Test
    void updateCanRemoveExistingImageWithoutTouchingStaticSeed() {
        Banner created = bannerService.create(banner("Баннер с картинкой", 500)
                .showInHome(true).active(true).build(), null);
        created.setImageUrl("/img/banners/hero-drill-work.webp");
        bannerService.update(created.getId(), created, null, false);

        Banner form = banner("Обновлённый баннер", 500)
                .showInHome(true).active(true).build();
        bannerService.update(created.getId(), form, null, true);

        Banner updated = bannerService.findById(created.getId()).orElseThrow();
        assertThat(updated.getTitle()).isEqualTo("Обновлённый баннер");
        assertThat(updated.getImageUrl()).isNull();
    }

    @Test
    void updateSettingsPersistsValidValues() {
        BannerSettings settings = bannerService.updateSettings(false, 12, "FADE", false);

        assertThat(settings.isAutoplayEnabled()).isFalse();
        assertThat(settings.getIntervalSeconds()).isEqualTo(12);
        assertThat(settings.getTransition()).isEqualTo(BannerTransition.FADE);
        assertThat(settings.isPauseOnHover()).isFalse();
        assertThat(bannerService.getSettings().getIntervalSeconds()).isEqualTo(12);
    }

    @Test
    void updateSettingsRejectsIntervalOutOfRange() {
        assertThatThrownBy(() -> bannerService.updateSettings(true, 1, "SLIDE", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Интервал");
    }

    @Test
    void updateSettingsRejectsUnknownTransition() {
        assertThatThrownBy(() -> bannerService.updateSettings(true, 6, "ZOOM", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("переход");
    }

    private Banner.BannerBuilder banner(String title, int sortOrder) {
        return Banner.builder()
                .title(title)
                .sortOrder(sortOrder);
    }
}
