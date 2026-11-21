package ru.fisher.ToolsMarket.supplierimport.source;

import java.util.List;
import java.util.Locale;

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

    /** Верхний регистр, только буквы и цифры: «1010-02-fr0600» и «1010 02 FR0600» дают один ключ. */
    static String key(String value) {
        if (value == null) {
            return "";
        }
        return value.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
