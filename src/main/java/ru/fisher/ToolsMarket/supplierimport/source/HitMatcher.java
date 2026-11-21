package ru.fisher.ToolsMarket.supplierimport.source;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Выбирает из выдачи поиска только однозначные совпадения.
 * Никакого нечёткого сопоставления по названию: артикул карточки обязан совпасть с артикулом позиции
 * (регистр, пробелы, дефисы и точки не важны), а при отсутствии артикула модель должна входить в карточку.
 */
public final class HitMatcher {

    private HitMatcher() {
    }

    /**
     * @param sku    артикул из строки списка или null
     * @param models модели из строки списка (используются, только если артикула нет)
     * @return совпавшие карточки; пусто — не найдено, больше одной — неоднозначно
     */
    public static List<SearchHit> match(String sku, List<String> models, List<SearchHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return List.of();
        }
        if (sku != null && !sku.isBlank()) {
            String key = key(sku);
            return hits.stream()
                    .filter(h -> h.sku() != null && key(h.sku()).equals(key))
                    .toList();
        }
        if (models == null || models.isEmpty()) {
            return List.of();
        }
        List<String> modelKeys = models.stream().map(HitMatcher::key).filter(k -> !k.isEmpty()).toList();
        return hits.stream()
                .filter(h -> {
                    String haystack = key(h.title()) + key(h.sku());
                    return modelKeys.stream().anyMatch(haystack::contains);
                })
                .toList();
    }

    /** Ключ короче этого слишком общий: по нему префиксом совпадёт что угодно. */
    static final int MIN_NAME_KEY = 12;

    private static final Pattern PACKAGING_TAIL = Pattern.compile("\\s*\\(\\d+(?:/\\d+)*\\)\\s*$");
    private static final Pattern CUT_BRACKET_TAIL = Pattern.compile("\\s*\\([^)]*$");

    /**
     * Название из списка без хвоста упаковки «(36/6/1)» и без недописанной скобки: в xlsx названия обрезаны
     * примерно до 100 символов, а на сайте упаковки в названии нет.
     */
    public static String stripPackaging(String name) {
        if (name == null) {
            return "";
        }
        String result = name.trim();
        String previous;
        do {
            previous = result;
            result = PACKAGING_TAIL.matcher(result).replaceFirst("");
        } while (!result.equals(previous));
        return CUT_BRACKET_TAIL.matcher(result).replaceFirst("").trim();
    }

    /** Годится ли название для поиска: слишком короткое даёт случайные совпадения. */
    public static boolean isUsableName(String name) {
        return key(stripPackaging(name)).length() >= MIN_NAME_KEY;
    }

    /**
     * Сопоставление по названию для позиций без артикула и модели. Точное совпадение ключей приоритетнее.
     * Иначе берётся карточка, название которой начинается с названия из списка (сайт дописывает «Упаковка 5 шт.»),
     * но только если такая одна: при нескольких выбирать нечем, и позиция остаётся «не найдена».
     */
    public static List<SearchHit> matchByName(String name, List<SearchHit> hits) {
        String key = key(stripPackaging(name));
        if (key.length() < MIN_NAME_KEY || hits == null || hits.isEmpty()) {
            return List.of();
        }
        List<SearchHit> exact = hits.stream().filter(h -> key(h.title()).equals(key)).toList();
        if (!exact.isEmpty()) {
            return exact;
        }
        List<SearchHit> prefixed = hits.stream().filter(h -> key(h.title()).startsWith(key)).toList();
        return prefixed.size() == 1 ? prefixed : List.of();
    }

    /** Верхний регистр, только буквы и цифры: «1010-02-fr0600» и «1010 02 FR0600» дают один ключ. */
    static String key(String value) {
        if (value == null) {
            return "";
        }
        return value.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
