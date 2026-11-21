package ru.fisher.ToolsMarket.supplierimport.category;

import java.util.Locale;

/**
 * Ключ сравнения названий категорий. Регистр, «ё», пунктуация, пробелы и окончания не важны,
 * поэтому «Молоток» с сайта поставщика совпадает с нашими «Молотки».
 */
public final class CategoryNames {

    private static final int MIN_STEM = 3;

    private CategoryNames() {
    }

    public static String key(String name) {
        if (name == null) {
            return "";
        }
        String[] words = name.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim()
                .split(" ");
        StringBuilder key = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (key.length() > 0) {
                key.append(' ');
            }
            key.append(stem(word));
        }
        return key.toString();
    }

    /**
     * Отрезает окончание-гласную или мягкий знак (не короче {@value #MIN_STEM} букв) и убирает беглую гласную
     * в «-ок»/«-ек»: «молоток» и «молотки» дают одну основу «молотк».
     */
    private static String stem(String word) {
        String result = word;
        while (result.length() > MIN_STEM && "аяоеиыуюьй".indexOf(result.charAt(result.length() - 1)) >= 0) {
            result = result.substring(0, result.length() - 1);
        }
        if (result.length() > MIN_STEM + 1 && (result.endsWith("ок") || result.endsWith("ек"))) {
            result = result.substring(0, result.length() - 2) + "к";
        }
        return result;
    }
}
