package ru.fisher.ToolsMarket.service;

import com.sksamuel.scrimage.ImmutableImage;
import com.sksamuel.scrimage.webp.WebpWriter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.ServiceConfigurationError;
import java.util.Set;

/**
 * Переводит загруженные JPEG/PNG в WebP. Исходные WebP и GIF не перекодируются,
 * а при ошибке декодирования или отсутствии выигрыша возвращается оригинал.
 */
@Component
@Slf4j
public class WebpImageConverter {

    private static final Set<String> CONVERTIBLE_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".jfif", ".png");
    private static final Set<String> CONVERTIBLE_CONTENT_TYPES = Set.of(
            "image/jpeg", "image/png");
    private static final Set<String> SKIPPED_EXTENSIONS = Set.of(".webp", ".gif");
    private static final Set<String> SKIPPED_CONTENT_TYPES = Set.of(
            "image/webp", "image/gif");

    private final int quality;

    public WebpImageConverter(@Value("${app.images.webp.quality:82}") int quality) {
        this.quality = Math.max(1, Math.min(100, quality));
    }

    public Result convert(byte[] original, String originalExtension, String contentType) {
        String extension = normalizeExtension(originalExtension);
        String type = normalizeContentType(contentType);

        if (SKIPPED_EXTENSIONS.contains(extension) || SKIPPED_CONTENT_TYPES.contains(type)) {
            if ("image/webp".equals(type)) {
                return new Result(original, ".webp", false);
            }
            if ("image/gif".equals(type)) {
                return new Result(original, ".gif", false);
            }
            return new Result(original, extension.isEmpty() ? ".webp" : extension, false);
        }
        if (!CONVERTIBLE_EXTENSIONS.contains(extension)
                && !CONVERTIBLE_CONTENT_TYPES.contains(type)) {
            return new Result(original, extension.isEmpty() ? ".jpg" : extension, false);
        }

        try {
            ImmutableImage image = ImmutableImage.loader()
                    .detectOrientation(true)
                    .detectMetadata(false)
                    .fromBytes(original);
            byte[] webp = image
                    .forWriter(new WebpWriter().withQ(quality))
                    .bytes();
            if (webp.length == 0 || webp.length >= original.length) {
                log.debug("WebP не меньше оригинала ({} >= {}), оставляю {}",
                        webp.length, original.length, extension);
                return new Result(original, extension, false);
            }
            return new Result(webp, ".webp", true);
        } catch (Exception | LinkageError | ServiceConfigurationError e) {
            log.warn("Не удалось конвертировать изображение в WebP, сохраняю оригинал: {}",
                    e.getMessage());
            return new Result(original, extension.isEmpty() ? ".jpg" : extension, false);
        }
    }

    private static String normalizeExtension(String extension) {
        if (extension == null) {
            return "";
        }
        String normalized = extension.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return "";
        }
        return normalized.startsWith(".") ? normalized : "." + normalized;
    }

    private static String normalizeContentType(String contentType) {
        if (contentType == null) {
            return "";
        }
        int semicolon = contentType.indexOf(';');
        String base = semicolon >= 0 ? contentType.substring(0, semicolon) : contentType;
        return base.trim().toLowerCase(Locale.ROOT);
    }

    public record Result(byte[] bytes, String extension, boolean converted) {
    }
}
