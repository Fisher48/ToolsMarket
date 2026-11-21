package ru.fisher.ToolsMarket.supplierimport.category;

import java.util.Locale;

/**
 * Slug для {@code category.title}: «Прочий инструмент» → {@code prochiy_instrument}.
 * Совпадает с тем, как названия категорий записаны в БД существующими импортёрами.
 */
public final class Slugs {

    private static final int MAX_LENGTH = 200;
    // Алфавит без «ё», порядок как в Unicode: а … я.
    private static final String[] LETTERS = {
            "a", "b", "v", "g", "d", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p", "r", "s", "t", "u",
            "f", "kh", "ts", "ch", "sh", "shch", "", "y", "", "e", "yu", "ya"};

    private Slugs() {
    }

    public static String of(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder latin = new StringBuilder();
        for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
            if (c == 'ё') {
                latin.append("yo");
            } else if (c >= 'а' && c <= 'я') {
                latin.append(LETTERS[c - 'а']);
            } else {
                latin.append(c);
            }
        }
        String slug = latin.toString()
                .replaceAll("[^a-z0-9\\s-]", "")
                .replaceAll("[\\s-]+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_+|_+$", "");
        if (slug.length() > MAX_LENGTH) {
            slug = slug.substring(0, MAX_LENGTH).replaceAll("_+$", "");
        }
        return slug;
    }
}
