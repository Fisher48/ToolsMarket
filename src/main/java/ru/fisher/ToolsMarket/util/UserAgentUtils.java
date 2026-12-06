package ru.fisher.ToolsMarket.util;

import java.util.Locale;

/**
 * Определение ботов/краулеров по User-Agent.
 * Используется, чтобы не засчитывать просмотры товара от поисковых роботов и скриптов.
 * Отсутствующий или пустой User-Agent тоже считается ботом: реальные браузеры его всегда шлют.
 */
public final class UserAgentUtils {

    private static final String[] BOT_MARKERS = {
            "bot",
            "crawl",
            "spider",
            "slurp",
            "headless",
            "phantom",
            "python",
            "curl",
            "wget",
            "httpclient",
            "okhttp",
            "axios",
            "go-http",
            "java/",
            "scrapy",
            "ahrefs",
            "semrush"
    };

    private UserAgentUtils() {
    }

    public static boolean isBot(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return true;
        }
        String lower = userAgent.toLowerCase(Locale.ROOT);
        for (String marker : BOT_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
