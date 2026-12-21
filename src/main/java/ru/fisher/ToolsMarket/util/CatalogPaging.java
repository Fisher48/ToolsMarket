package ru.fisher.ToolsMarket.util;

import java.util.List;

public final class CatalogPaging {

    public static final int DEFAULT_SIZE = 20;
    public static final List<Integer> ALLOWED_SIZES = List.of(20, 40, 60, 100);
    public static final String PAGE_SIZE_COOKIE = "catalog_page_size";
    public static final int PAGE_SIZE_COOKIE_MAX_AGE_SECONDS = 365 * 24 * 60 * 60;

    private CatalogPaging() {
    }

    public static int resolve(Integer sizeParam, String cookieValue) {
        if (isAllowed(sizeParam)) {
            return sizeParam;
        }
        Integer fromCookie = parse(cookieValue);
        if (isAllowed(fromCookie)) {
            return fromCookie;
        }
        return DEFAULT_SIZE;
    }

    public static boolean isAllowed(Integer size) {
        return size != null && ALLOWED_SIZES.contains(size);
    }

    private static Integer parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
