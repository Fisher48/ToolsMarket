package ru.fisher.ToolsMarket.supplierimport;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.models.ProductImage;
import ru.fisher.ToolsMarket.service.ImageStorageService;
import ru.fisher.ToolsMarket.supplierimport.category.Slugs;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;
import ru.fisher.ToolsMarket.util.CustomMultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Скачивает картинки товара с сайта поставщика в {@code uploads/products} (через ImageStorageService).
 * Берутся только JPEG, PNG, WebP и GIF до 5 МБ; SVG не принимается (может содержать скрипты).
 * Ошибка одной картинки не мешает остальным.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageDownloader {

    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final Map<String, String> EXTENSIONS = Map.of(
            "image/jpeg", ".jpg", "image/png", ".png", "image/webp", ".webp", "image/gif", ".gif");

    private final PoliteHttpClient http;
    private final ImageStorageService storage;

    /**
     * @param fileKey артикул или имя, из которого строится имя файла
     * @return сохранённые картинки (ещё не привязаны к товару), в порядке ссылок
     */
    public List<ProductImage> download(List<String> urls, String fileKey, String alt) {
        List<ProductImage> saved = new ArrayList<>();
        if (urls == null) {
            return saved;
        }
        String key = Slugs.of(fileKey);
        if (key.isEmpty()) {
            key = "product";
        }
        for (String url : urls) {
            if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                continue;
            }
            try {
                PoliteHttpClient.Binary binary = http.getBinary(url, MAX_BYTES);
                String contentType = normalize(binary.contentType());
                String extension = EXTENSIONS.get(contentType);
                if (extension == null || binary.bytes().length == 0) {
                    log.warn("Картинка пропущена (тип {}): {}", contentType, url);
                    continue;
                }
                ProductImage image = storage.saveImage(
                        new CustomMultipartFile("image", "image" + extension, contentType, binary.bytes()), key);
                image.setAlt(alt == null ? null : alt.length() > 255 ? alt.substring(0, 255) : alt);
                saved.add(image);
            } catch (Exception e) {
                log.warn("Не удалось скачать картинку {}: {}", url, e.getMessage());
            }
        }
        return saved;
    }

    private static String normalize(String contentType) {
        if (contentType == null) {
            return "";
        }
        int semicolon = contentType.indexOf(';');
        return (semicolon >= 0 ? contentType.substring(0, semicolon) : contentType).trim().toLowerCase(Locale.ROOT);
    }
}
