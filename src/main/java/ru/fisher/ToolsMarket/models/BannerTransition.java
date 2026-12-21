package ru.fisher.ToolsMarket.models;

import java.util.Arrays;
import java.util.Optional;

public enum BannerTransition {
    SLIDE("slide", "Плавная прокрутка"),
    FADE("fade", "Затухание");

    private final String key;
    private final String displayName;

    BannerTransition(String key, String displayName) {
        this.key = key;
        this.displayName = displayName;
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public static Optional<BannerTransition> fromValue(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String trimmed = value.trim();
        return Arrays.stream(values())
                .filter(item -> item.name().equalsIgnoreCase(trimmed)
                        || item.key.equalsIgnoreCase(trimmed))
                .findFirst();
    }
}
