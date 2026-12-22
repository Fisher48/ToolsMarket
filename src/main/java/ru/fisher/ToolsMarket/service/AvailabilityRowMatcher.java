package ru.fisher.ToolsMarket.service;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.models.Product;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Строгий матчер строк Excel со справочником товаров: SKU в начале строки,
 * точное нормализованное название, базовое название до первой скобки (с цифрой)
 * и код модели STAVR.
 */
@Component
public class AvailabilityRowMatcher {

    public enum MatchMethod {
        SKU,
        NAME,
        BASE,
        MODEL
    }

    private static final String STAVR_SITE = "stavr-tools.ru";
    private static final Pattern STAVR_BRAND = Pattern.compile(
            "(?<![a-zа-я])stavr(?![a-zа-я])");
    private static final Pattern MODEL_CODE = Pattern.compile(
            "(?<![A-Za-z0-9])(SID|SCW|ST|SPW|SWI|SBN|SDD|SSG|SOS|SBH|SCS|SRS|SDM|SJS|SAG|SWS|SSP|SLM|SPL|SPR|SHD|SR)"
                    + "\\s?(\\d[\\p{L}0-9]*(?:[-/][\\p{L}0-9]+)*)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    public record Index(
            Map<String, List<Product>> bySku,
            List<String> skuKeysLongestFirst,
            Map<String, List<Product>> byName,
            Map<String, List<Product>> byBase,
            Map<String, List<Product>> byModel
    ) {
    }

    public record Resolution(
            Product product,
            MatchMethod method,
            List<Product> ambiguousCandidates,
            MatchMethod ambiguousMethod
    ) {
        public boolean isAmbiguous() {
            return !ambiguousCandidates.isEmpty();
        }

        public boolean isMatched() {
            return product != null;
        }
    }

    public Index buildIndex(Collection<Product> products) {
        Map<String, List<Product>> bySku = new LinkedHashMap<>();
        Map<String, List<Product>> byName = new LinkedHashMap<>();
        Map<String, List<Product>> byBase = new LinkedHashMap<>();
        Map<String, List<Product>> byModel = new LinkedHashMap<>();

        for (Product product : products) {
            String sku = normalizeSku(product.getSku());
            if (!sku.isEmpty()) {
                bySku.computeIfAbsent(sku, key -> new ArrayList<>()).add(product);
            }
            String name = normalizeName(product.getName());
            if (!name.isEmpty()) {
                byName.computeIfAbsent(name, key -> new ArrayList<>()).add(product);
            }
            String base = baseName(product.getName());
            if (!base.isEmpty() && containsDigit(base)) {
                byBase.computeIfAbsent(base, key -> new ArrayList<>()).add(product);
            }
            String model = extractModelCode(product.getName());
            if (model != null) {
                addUnique(byModel, model, product);
            }
            String skuModel = extractModelCode(product.getSku());
            if (skuModel != null && !skuModel.equals(model)) {
                addUnique(byModel, skuModel, product);
            }
        }

        List<String> keys = new ArrayList<>(bySku.keySet());
        keys.sort(Comparator.comparingInt(String::length).reversed());
        return new Index(bySku, keys, byName, byBase, byModel);
    }

    public Resolution resolve(String rawText, Index index) {
        String text = rawText == null ? "" : rawText.replace('\u00A0', ' ').strip();
        if (text.isEmpty()) {
            return new Resolution(null, null, List.of(), null);
        }

        String lowerText = text.toLowerCase(Locale.ROOT);
        for (String sku : index.skuKeysLongestFirst()) {
            if (lowerText.startsWith(sku)
                    && (lowerText.length() == sku.length()
                    || Character.isWhitespace(lowerText.charAt(sku.length())))) {
                List<Product> candidates = index.bySku().get(sku);
                if (candidates.size() == 1) {
                    return new Resolution(candidates.get(0), MatchMethod.SKU, List.of(), null);
                }
                return ambiguous(candidates, MatchMethod.SKU);
            }
        }

        String normalized = normalizeName(text);
        if (!normalized.isEmpty()) {
            List<Product> candidates = index.byName().get(normalized);
            if (candidates != null) {
                if (candidates.size() == 1) {
                    return new Resolution(candidates.get(0), MatchMethod.NAME, List.of(), null);
                }
                return ambiguous(candidates, MatchMethod.NAME);
            }
        }

        String base = baseName(text);
        if (!base.isEmpty() && containsDigit(base)) {
            List<Product> candidates = index.byBase().get(base);
            if (candidates != null) {
                if (candidates.size() == 1) {
                    return new Resolution(candidates.get(0), MatchMethod.BASE, List.of(), null);
                }
                return ambiguous(candidates, MatchMethod.BASE);
            }
        }

        if (mentionsStavr(text) && !looksLikeAccessory(text)) {
            String model = extractModelCode(text);
            if (model != null) {
                List<Product> candidates = index.byModel().get(model);
                if (candidates != null) {
                    List<Product> stavrCandidates = candidates.stream()
                            .filter(product -> STAVR_SITE.equalsIgnoreCase(product.getSourceSite()))
                            .toList();
                    if (stavrCandidates.size() == 1) {
                        return new Resolution(stavrCandidates.get(0), MatchMethod.MODEL,
                                List.of(), null);
                    }
                    if (stavrCandidates.size() > 1) {
                        return ambiguous(stavrCandidates, MatchMethod.MODEL);
                    }
                }
            }
        }

        return new Resolution(null, null, List.of(), null);
    }

    public static String baseName(String value) {
        if (value == null) {
            return "";
        }
        int parenIndex = value.indexOf('(');
        String prefix = parenIndex >= 0 ? value.substring(0, parenIndex) : value;
        return normalizeName(prefix);
    }

    public static boolean containsDigit(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.isDigit(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    public static boolean mentionsStavr(String value) {
        return value != null
                && STAVR_BRAND.matcher(value.toLowerCase(Locale.ROOT)).find();
    }

    private static boolean looksLikeAccessory(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        for (String stem : List.of("адаптер", "переходник", "насад", "аксессуар",
                "держател", "хвостовик", "запасн")) {
            int from = 0;
            while (true) {
                int index = lower.indexOf(stem, from);
                if (index < 0) {
                    break;
                }
                boolean leftBoundary = index == 0 || !Character.isLetter(lower.charAt(index - 1));
                if (leftBoundary) {
                    return true;
                }
                from = index + stem.length();
            }
        }
        return false;
    }

    public static String extractModelCode(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = MODEL_CODE.matcher(value);
        if (!matcher.find()) {
            return null;
        }
        return normalizeModelCode(matcher.group(1) + matcher.group(2));
    }

    private static String normalizeModelCode(String value) {
        String upper = value.toUpperCase(Locale.ROOT)
                .replace('А', 'A')
                .replace('В', 'B')
                .replace('Е', 'E')
                .replace('К', 'K')
                .replace('М', 'M')
                .replace('Н', 'H')
                .replace('О', 'O')
                .replace('Р', 'P')
                .replace('С', 'C')
                .replace('Т', 'T')
                .replace('У', 'Y')
                .replace('Х', 'X');
        return upper.replaceAll("[\\s\\-/]+", "");
    }

    private static void addUnique(Map<String, List<Product>> index, String key, Product product) {
        List<Product> candidates = index.computeIfAbsent(key, k -> new ArrayList<>());
        if (!candidates.contains(product)) {
            candidates.add(product);
        }
    }

    public static String normalizeName(String value) {
        if (value == null) {
            return "";
        }
        String lower = value.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replace('№', ' ');

        StringBuilder result = new StringBuilder(lower.length());
        boolean pendingSpace = false;
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.isLetterOrDigit(ch) || ch == '_') {
                if (pendingSpace && result.length() > 0) {
                    result.append(' ');
                }
                result.append(ch);
                pendingSpace = false;
            } else {
                pendingSpace = true;
            }
        }
        return result.toString();
    }

    public static String normalizeSku(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\u00A0', ' ')
                .strip()
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
    }

    private Resolution ambiguous(List<Product> candidates, MatchMethod method) {
        return new Resolution(null, null, Collections.unmodifiableList(new ArrayList<>(candidates)), method);
    }
}
