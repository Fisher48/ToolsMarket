package ru.fisher.ToolsMarket.supplierimport.source;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Выбирает из выдачи поиска только однозначные совпадения.
 * Быстрый путь — артикул, модель или точное название; запасной путь для BOHRER — совпадение
 * по названию и характеристикам карточки. Неоднозначность всегда остаётся «не найдено».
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
    private static final Pattern BRACKET = Pattern.compile("\\(([^)]*)\\)|\\(([^)]*)$");
    private static final Pattern PACKAGING_GROUP = Pattern.compile("\\d+(?:/\\d+)*");
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+(?:[.,хx][\\p{L}\\p{N}]+)*");
    private static final Pattern DECIMAL = Pattern.compile("\\d+[.,]\\d+");
    private static final List<String> ENDINGS = List.of(
            "ированное", "ированная", "ированные", "ированный",
            "ыми", "ими", "ого", "его", "ому", "ему", "ых", "их", "ым", "им",
            "ая", "ое", "ые", "ий", "ый", "ой", "ем", "ом", "ей", "ою", "ею",
            "ах", "ях", "ие");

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

    private static final Pattern LATIN_DIAMETER = Pattern.compile("(?<![\\p{L}\\p{N}])d(?=\\d)", Pattern.CASE_INSENSITIVE);

    /**
     * Запрос для сайтов, где диаметр пишут знаком «Ø» (kraton.ru): в списке он записан латинской «d» («d14х600»),
     * и по такому запросу сайт ничего не находит.
     */
    public static String withDiameterSign(String name) {
        return name == null ? "" : LATIN_DIAMETER.matcher(name).replaceAll("Ø");
    }

    /** Годится ли название для поиска: слишком короткое даёт случайные совпадения. */
    public static boolean isUsableName(String name) {
        return key(stripPackaging(name)).length() >= MIN_NAME_KEY;
    }

    /**
     * Сопоставление по названию для позиций без артикула и модели.
     * <p>
     * Точное совпадение ключей приоритетнее. Иначе берётся карточка, название которой начинается с названия
     * из списка (сайт дописывает «Упаковка 5 шт.») или, наоборот, название из списка начинается с названия
     * карточки (в списке бывают лишние уточнения вроде «(круглый боек, белая резина)», которых на сайте нет).
     * В обоих случаях карточка должна быть одна: при нескольких выбирать нечем, и позиция остаётся «не найдена».
     */
    public static List<SearchHit> matchByName(String name, List<SearchHit> hits) {
        String nameKey = key(stripPackaging(name));
        if (nameKey.length() < MIN_NAME_KEY || hits == null || hits.isEmpty()) {
            return List.of();
        }
        List<SearchHit> exact = hits.stream().filter(h -> key(h.title()).equals(nameKey)).toList();
        if (!exact.isEmpty()) {
            return exact;
        }
        List<SearchHit> prefixed = hits.stream()
                .filter(h -> {
                    String titleKey = key(h.title());
                    return titleKey.startsWith(nameKey)
                            || (titleKey.length() >= MIN_NAME_KEY && nameKey.startsWith(titleKey));
                })
                .toList();
        return prefixed.size() == 1 ? prefixed : List.of();
    }

    public static String coreName(String name) {
        if (name == null) {
            return "";
        }
        return BRACKET.matcher(name.trim()).replaceAll(" ").replaceAll("\\s+", " ").trim();
    }

    public static List<SupplierProduct> matchByNameWithSpecs(String name, List<SupplierProduct> products) {
        if (products == null || products.isEmpty()) {
            return List.of();
        }
        NameParts parts = splitName(name);
        if (parts.hard().isEmpty()) {
            return List.of();
        }
        List<Candidate> passing = new ArrayList<>();
        for (SupplierProduct product : products) {
            if (product == null) {
                continue;
            }
            Set<String> card = productTokens(product);
            if (!coversAll(card, parts.hard())) {
                continue;
            }
            passing.add(new Candidate(product, coverage(card, parts.soft())));
        }
        if (passing.isEmpty()) {
            return List.of();
        }
        int best = passing.stream().mapToInt(Candidate::score).max().orElse(0);
        List<Candidate> winners = passing.stream().filter(c -> c.score() == best).toList();
        return winners.size() == 1 ? List.of(winners.get(0).product()) : List.of();
    }

    public static List<SearchHit> sortByTitleCoverage(String name, List<SearchHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return List.of();
        }
        NameParts parts = splitName(name);
        return hits.stream()
                .sorted(Comparator.comparingInt((SearchHit h) -> coverage(tokenize(h.title()), parts.hard())).reversed())
                .toList();
    }

    private static NameParts splitName(String name) {
        if (name == null) {
            return new NameParts(Set.of(), Set.of());
        }
        String text = name.trim();
        Matcher matcher = BRACKET.matcher(text);
        StringBuilder hardText = new StringBuilder();
        Set<String> soft = new LinkedHashSet<>();
        int last = 0;
        while (matcher.find()) {
            hardText.append(text, last, matcher.start());
            String group = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (group != null && !PACKAGING_GROUP.matcher(group.trim()).matches()) {
                soft.addAll(tokenize(group));
            }
            last = matcher.end();
        }
        hardText.append(text.substring(last));
        return new NameParts(tokenize(hardText.toString()), soft);
    }

    private static Set<String> productTokens(SupplierProduct product) {
        Set<String> tokens = new LinkedHashSet<>(tokenize(product.name()));
        if (product.specs() != null) {
            for (RawSpec spec : product.specs()) {
                tokens.addAll(tokenize(spec.name()));
                tokens.addAll(tokenize(spec.value()));
            }
        }
        return tokens;
    }

    private static Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        String prepared = text.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replace('ø', 'd')
                .replace('х', 'x')
                .replace("-", "");
        Matcher matcher = TOKEN.matcher(prepared);
        Set<String> tokens = new LinkedHashSet<>();
        while (matcher.find()) {
            String token = normalizeNumber(matcher.group());
            String stem = stem(token);
            if (stem.length() >= 2) {
                tokens.add(stem);
            }
        }
        return tokens;
    }

    private static String normalizeNumber(String token) {
        if (!DECIMAL.matcher(token).matches()) {
            return token;
        }
        return new BigDecimal(token.replace(',', '.')).stripTrailingZeros().toPlainString();
    }

    private static String stem(String token) {
        for (String ending : ENDINGS) {
            if (token.endsWith(ending) && token.length() - ending.length() >= 4) {
                return token.substring(0, token.length() - ending.length());
            }
        }
        return token;
    }

    private static boolean coversAll(Set<String> card, Set<String> hard) {
        for (String token : hard) {
            if (!covers(card, token)) {
                return false;
            }
        }
        return true;
    }

    private static int coverage(Set<String> card, Set<String> tokens) {
        int result = 0;
        for (String token : tokens) {
            if (covers(card, token)) {
                result++;
            }
        }
        return result;
    }

    private static boolean covers(Set<String> card, String token) {
        if (card.contains(token)) {
            return true;
        }
        if (token.length() < 5) {
            return false;
        }
        for (String candidate : card) {
            if (candidate.length() >= token.length() && candidate.startsWith(token)) {
                return true;
            }
        }
        return false;
    }

    private record NameParts(Set<String> hard, Set<String> soft) {
    }

    private record Candidate(SupplierProduct product, int score) {
    }

    /**
     * Верхний регистр, только буквы и цифры: «1010-02-fr0600» и «1010 02 FR0600» дают один ключ.
     * «Ø» — это знак диаметра, а не буква: в списке диаметр пишут через «d» («d10х1000»), поэтому оба
     * варианта приводятся к «D».
     */
    static String key(String value) {
        if (value == null) {
            return "";
        }
        return value.toUpperCase(Locale.ROOT)
                .replace('Ø', 'D')
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
