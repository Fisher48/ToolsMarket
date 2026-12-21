package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import ru.fisher.ToolsMarket.dto.BannerDTO.BannerSlideDto;
import ru.fisher.ToolsMarket.models.Banner;
import ru.fisher.ToolsMarket.models.BannerPage;
import ru.fisher.ToolsMarket.models.BannerSettings;
import ru.fisher.ToolsMarket.models.BannerTransition;
import ru.fisher.ToolsMarket.repository.BannerRepository;
import ru.fisher.ToolsMarket.repository.BannerSettingsRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class BannerService {

    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_EYEBROW_LENGTH = 255;
    private static final int MAX_ACCENT_LENGTH = 255;
    private static final int MAX_SUBTITLE_LENGTH = 2000;
    private static final int MAX_CTA_TEXT_LENGTH = 100;
    private static final int MAX_CTA_URL_LENGTH = 1024;
    private static final int MIN_INTERVAL_SECONDS = 2;
    private static final int MAX_INTERVAL_SECONDS = 60;

    private final BannerRepository bannerRepository;
    private final BannerSettingsRepository bannerSettingsRepository;
    private final ImageStorageService imageStorageService;

    @Transactional(readOnly = true)
    public List<BannerSlideDto> getHomeBanners() {
        return bannerRepository.findByShowInHomeTrueAndActiveTrueOrderBySortOrderAscIdAsc()
                .stream()
                .map(this::toSlide)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<BannerSlideDto> getPageBanner(BannerPage page) {
        if (page == null) {
            return Optional.empty();
        }
        return bannerRepository
                .findFirstByPageKeyAndActiveTrueOrderBySortOrderAscIdAsc(page)
                .map(this::toSlide);
    }

    @Transactional(readOnly = true)
    public BannerSettings getSettings() {
        return bannerSettingsRepository.findById(BannerSettings.SINGLETON_ID)
                .orElseGet(BannerSettings::defaults);
    }

    @Transactional(readOnly = true)
    public List<Banner> findAll() {
        return bannerRepository.findAllByOrderBySortOrderAscIdAsc();
    }

    @Transactional(readOnly = true)
    public Optional<Banner> findById(Long id) {
        return bannerRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public int getNextSortOrder() {
        return bannerRepository.findAll().stream()
                .map(Banner::getSortOrder)
                .filter(java.util.Objects::nonNull)
                .mapToInt(Integer::intValue)
                .max()
                .orElse(0) + 1;
    }

    @Transactional
    public Banner create(Banner form, MultipartFile image) {
        Banner banner = new Banner();
        applyFields(banner, form);
        banner.setShowInHome(form.isShowInHome());
        banner.setActive(form.isActive());
        banner.setSortOrder(form.getSortOrder() != null
                ? form.getSortOrder()
                : getNextSortOrder());
        validate(banner);

        String uploadedUrl = saveImage(image);
        banner.setImageUrl(uploadedUrl);

        Instant now = Instant.now();
        banner.setCreatedAt(now);
        banner.setUpdatedAt(now);

        try {
            Banner saved = bannerRepository.saveAndFlush(banner);
            log.info("Баннер создан: id={}, title={}", saved.getId(), saved.getTitle());
            return saved;
        } catch (RuntimeException e) {
            if (uploadedUrl != null) {
                imageStorageService.deleteBannerImage(uploadedUrl);
            }
            throw e;
        }
    }

    @Transactional
    public Banner update(Long id, Banner form, MultipartFile image, boolean deleteImage) {
        Banner existing = bannerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Баннер не найден"));

        String oldImageUrl = existing.getImageUrl();
        applyFields(existing, form);
        existing.setShowInHome(form.isShowInHome());
        existing.setActive(form.isActive());
        if (form.getSortOrder() != null) {
            existing.setSortOrder(form.getSortOrder());
        }
        validate(existing);

        String uploadedUrl = null;
        if (image != null && !image.isEmpty()) {
            uploadedUrl = imageStorageService.saveBannerImage(image);
            existing.setImageUrl(uploadedUrl);
        } else if (deleteImage) {
            existing.setImageUrl(null);
        }
        existing.setUpdatedAt(Instant.now());

        try {
            Banner saved = bannerRepository.saveAndFlush(existing);
            if (uploadedUrl != null || deleteImage) {
                imageStorageService.deleteBannerImage(oldImageUrl);
            }
            log.info("Баннер обновлён: id={}, title={}", saved.getId(), saved.getTitle());
            return saved;
        } catch (RuntimeException e) {
            if (uploadedUrl != null) {
                imageStorageService.deleteBannerImage(uploadedUrl);
            }
            throw e;
        }
    }

    @Transactional
    public void delete(Long id) {
        Banner banner = bannerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Баннер не найден"));
        String imageUrl = banner.getImageUrl();
        bannerRepository.delete(banner);
        bannerRepository.flush();
        imageStorageService.deleteBannerImage(imageUrl);
        log.info("Баннер удалён: id={}", id);
    }

    @Transactional
    public void move(Long id, int direction) {
        if (direction != -1 && direction != 1) {
            throw new IllegalArgumentException("Направление сортировки должно быть -1 или 1");
        }
        List<Banner> banners = new ArrayList<>(bannerRepository.findAllByOrderBySortOrderAscIdAsc());
        int index = -1;
        for (int i = 0; i < banners.size(); i++) {
            if (banners.get(i).getId().equals(id)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            throw new IllegalArgumentException("Баннер не найден");
        }
        int target = index + direction;
        if (target < 0 || target >= banners.size()) {
            return;
        }
        Collections.swap(banners, index, target);
        for (int i = 0; i < banners.size(); i++) {
            banners.get(i).setSortOrder(i);
        }
        bannerRepository.saveAll(banners);
    }

    @Transactional
    public BannerSettings updateSettings(boolean autoplayEnabled, int intervalSeconds,
                                         String transitionValue, boolean pauseOnHover) {
        if (intervalSeconds < MIN_INTERVAL_SECONDS || intervalSeconds > MAX_INTERVAL_SECONDS) {
            throw new IllegalArgumentException("Интервал должен быть от "
                    + MIN_INTERVAL_SECONDS + " до " + MAX_INTERVAL_SECONDS + " секунд");
        }
        BannerTransition transition = BannerTransition.fromValue(transitionValue)
                .orElseThrow(() -> new IllegalArgumentException("Недопустимый переход слайдов"));

        BannerSettings settings = bannerSettingsRepository.findById(BannerSettings.SINGLETON_ID)
                .orElseGet(BannerSettings::defaults);
        settings.setId(BannerSettings.SINGLETON_ID);
        settings.setAutoplayEnabled(autoplayEnabled);
        settings.setIntervalSeconds(intervalSeconds);
        settings.setTransition(transition);
        settings.setPauseOnHover(pauseOnHover);
        return bannerSettingsRepository.save(settings);
    }

    private void applyFields(Banner target, Banner form) {
        target.setEyebrow(trimToNull(form.getEyebrow()));
        target.setTitle(normalizeMultiline(form.getTitle()));
        target.setAccentWord(trimToNull(form.getAccentWord()));
        target.setSubtitle(normalizeMultiline(form.getSubtitle()));
        target.setCtaText(trimToNull(form.getCtaText()));
        target.setCtaUrl(trimToNull(form.getCtaUrl()));
        target.setPageKey(form.getPageKey());
    }

    private void validate(Banner banner) {
        if (!StringUtils.hasText(banner.getTitle())) {
            throw new IllegalArgumentException("Заголовок обязателен");
        }
        if (banner.getTitle().length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Заголовок не длиннее " + MAX_TITLE_LENGTH + " символов");
        }
        if (banner.getEyebrow() != null && banner.getEyebrow().length() > MAX_EYEBROW_LENGTH) {
            throw new IllegalArgumentException("Надпись над заголовком не длиннее "
                    + MAX_EYEBROW_LENGTH + " символов");
        }
        if (banner.getAccentWord() != null) {
            if (banner.getAccentWord().length() > MAX_ACCENT_LENGTH) {
                throw new IllegalArgumentException("Слово-акцент не длиннее "
                        + MAX_ACCENT_LENGTH + " символов");
            }
            if (!containsIgnoreCase(banner.getTitle(), banner.getAccentWord())) {
                throw new IllegalArgumentException("Слово-акцент должно встречаться в заголовке");
            }
        }
        if (banner.getSubtitle() != null && banner.getSubtitle().length() > MAX_SUBTITLE_LENGTH) {
            throw new IllegalArgumentException("Подзаголовок не длиннее "
                    + MAX_SUBTITLE_LENGTH + " символов");
        }
        if (banner.getCtaText() != null && banner.getCtaText().length() > MAX_CTA_TEXT_LENGTH) {
            throw new IllegalArgumentException("Текст кнопки не длиннее "
                    + MAX_CTA_TEXT_LENGTH + " символов");
        }
        if (banner.getCtaUrl() != null) {
            if (banner.getCtaUrl().length() > MAX_CTA_URL_LENGTH) {
                throw new IllegalArgumentException("Ссылка кнопки не длиннее "
                        + MAX_CTA_URL_LENGTH + " символов");
            }
            if (!isValidCtaUrl(banner.getCtaUrl())) {
                throw new IllegalArgumentException(
                        "Ссылка кнопки должна начинаться с /, http:// или https://");
            }
        }
        if ((banner.getCtaText() == null) != (banner.getCtaUrl() == null)) {
            throw new IllegalArgumentException("Для кнопки заполните и текст, и ссылку");
        }
        if (banner.getSortOrder() == null || banner.getSortOrder() < 0) {
            throw new IllegalArgumentException("Порядок сортировки не может быть отрицательным");
        }
    }

    private String saveImage(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            return null;
        }
        return imageStorageService.saveBannerImage(image);
    }

    private BannerSlideDto toSlide(Banner banner) {
        String title = banner.getTitle() == null ? "" : banner.getTitle();
        String prefix = title;
        String accentPart = null;
        String suffix = null;
        if (banner.getAccentWord() != null) {
            int index = indexOfIgnoreCase(title, banner.getAccentWord());
            if (index >= 0) {
                prefix = title.substring(0, index);
                accentPart = title.substring(index, index + banner.getAccentWord().length());
                suffix = title.substring(index + banner.getAccentWord().length());
            }
        }

        String ctaText = trimToNull(banner.getCtaText());
        String ctaUrl = trimToNull(banner.getCtaUrl());
        if (ctaText == null || !isValidCtaUrl(ctaUrl)) {
            ctaText = null;
            ctaUrl = null;
        }

        return BannerSlideDto.builder()
                .id(banner.getId())
                .eyebrow(trimToNull(banner.getEyebrow()))
                .titlePrefix(prefix)
                .titleAccent(accentPart)
                .titleSuffix(suffix)
                .subtitle(trimToNull(banner.getSubtitle()))
                .imageUrl(trimToNull(banner.getImageUrl()))
                .ctaText(ctaText)
                .ctaUrl(ctaUrl)
                .altText(flattenWhitespace(title))
                .build();
    }

    private boolean containsIgnoreCase(String text, String fragment) {
        return text != null && fragment != null
                && indexOfIgnoreCase(text, fragment) >= 0;
    }

    private int indexOfIgnoreCase(String text, String fragment) {
        return text.toLowerCase(Locale.ROOT)
                .indexOf(fragment.toLowerCase(Locale.ROOT));
    }

    private boolean isValidCtaUrl(String rawUrl) {
        if (!StringUtils.hasText(rawUrl)) {
            return false;
        }
        String url = rawUrl.trim();
        for (int i = 0; i < url.length(); i++) {
            char ch = url.charAt(i);
            if (Character.isWhitespace(ch) || Character.isSpaceChar(ch)
                    || Character.isISOControl(ch) || ch == '\\') {
                return false;
            }
        }
        if (url.startsWith("//")) {
            return false;
        }
        return url.startsWith("/")
                || url.regionMatches(true, 0, "http://", 0, 7)
                || url.regionMatches(true, 0, "https://", 0, 8);
    }

    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private String normalizeMultiline(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.replace("\r\n", "\n")
                .replace('\r', '\n')
                .trim();
    }

    private String flattenWhitespace(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }
}
