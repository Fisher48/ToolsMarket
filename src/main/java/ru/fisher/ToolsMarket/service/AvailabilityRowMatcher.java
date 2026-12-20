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

/**
 * Строгий матчер строк Excel со справочником товаров: SKU в начале строки,
 * точное нормализованное название и полное название с уточнением в скобках.
 */
@Component
public class AvailabilityRowMatcher {

    public enum MatchMethod {
        SKU,
        NAME,
        NAME_WITH_DETAILS
    }

    public record Index(
            Map<String, List<Product>> bySku,
            List<String> skuKeysLongestFirst,
            Map<String, List<Product>> byName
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

        for (Product product : products) {
            String sku = normalizeSku(product.getSku());
            if (!sku.isEmpty()) {
                bySku.computeIfAbsent(sku, key -> new ArrayList<>()).add(product);
            }
            String name = normalizeName(product.getName());
            if (!name.isEmpty()) {
                byName.computeIfAbsent(name, key -> new ArrayList<>()).add(product);
            }
        }

        List<String> keys = new ArrayList<>(bySku.keySet());
        keys.sort(Comparator.comparingInt(String::length).reversed());
        return new Index(bySku, keys, byName);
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

        int parenIndex = text.indexOf('(');
        if (parenIndex > 0) {
            String prefix = normalizeName(text.substring(0, parenIndex));
            if (!prefix.isEmpty()) {
                List<Product> candidates = index.byName().get(prefix);
                if (candidates != null) {
                    if (candidates.size() == 1) {
                        return new Resolution(candidates.get(0), MatchMethod.NAME_WITH_DETAILS,
                                List.of(), null);
                    }
                    return ambiguous(candidates, MatchMethod.NAME_WITH_DETAILS);
                }
            }
        }

        return new Resolution(null, null, List.of(), null);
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
