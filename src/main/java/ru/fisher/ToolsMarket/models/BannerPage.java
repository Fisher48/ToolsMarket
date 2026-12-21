package ru.fisher.ToolsMarket.models;

import java.util.Arrays;
import java.util.Optional;

public enum BannerPage {
    DELIVERY("delivery", "Доставка"),
    WARRANTY("warranty", "Гарантия"),
    HELP("help", "Помощь в подборе"),
    BUSINESS("business", "Для бизнеса");

    private final String key;
    private final String displayName;

    BannerPage(String key, String displayName) {
        this.key = key;
        this.displayName = displayName;
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public static Optional<BannerPage> fromKey(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        String trimmed = key.trim();
        return Arrays.stream(values())
                .filter(page -> page.name().equalsIgnoreCase(trimmed)
                        || page.key.equalsIgnoreCase(trimmed))
                .findFirst();
    }
}
