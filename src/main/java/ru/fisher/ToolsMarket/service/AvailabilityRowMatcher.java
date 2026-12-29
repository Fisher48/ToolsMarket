package ru.fisher.ToolsMarket.service;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.dto.AvailabilityRow;
import ru.fisher.ToolsMarket.models.AvailabilityAliasType;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductAvailabilityAlias;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Матчер строк Excel со справочником товаров: артикул, SKU, алиасы, коды,
 * точное название, базовое название до первой скобки и модель STAVR.
 */
@Component
public class AvailabilityRowMatcher {

    public enum MatchMethod {
        ARTICLE,
        SKU,
        ALIAS,
        CODE,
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
    private static final Pattern CODE_TOKEN = Pattern.compile(
            "[\\p{L}\\p{N}][\\p{L}\\p{N}._/-]*");
    private static final Pattern DIMENSION_LIKE = Pattern.compile(
            "(?iu)^(?:[dдøф]\\s*)?\\d+(?:[.,]\\d+)?"
                    + "(?:\\s*[xх×*/\\-]\\s*\\d+(?:[.,]\\d+)?)*"
                    + "(?:\\s*(?:мм/м|м3/ч|об/мин|об/с|л/мин|л/ч|мм|см|дм|мкм|мкр|км|"
                    + "втч|мач|квт|вт|кв|ач|бар|атм|мл|кг|мг|гр|шт|ед|дж|мин|нм|сс|зв|"
                    + "в|а|г|т|л|м|ч|с))?$");
    private static final Pattern THREAD_LIKE = Pattern.compile(
            "(?iu)^[mм]\\d+(?:[xх]\\d+(?:[.,]\\d+)?)?$");
    private static final Pattern SIZE_GRADE_LIKE = Pattern.compile(
            "(?iu)^\\d{1,4}[a-zа-я]{1,2}$");
    private static final Pattern GENERIC_DESCRIPTOR = Pattern.compile(
            "(?iu)^\\d+(?:[-xх][а-яa-z]{2,})+$");

    public record Index(
            Map<String, List<Product>> bySku,
            List<String> skuKeysLongestFirst,
            Map<String, List<Product>> byName,
            Map<String, List<Product>> byNameAlias,
            Map<String, List<Product>> byBase,
            Map<String, List<Product>> byModel,
            Map<String, List<Product>> byCodeAlias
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
        return buildIndex(products, List.of());
    }

    public Index buildIndex(Collection<Product> products,
                            Collection<ProductAvailabilityAlias> aliases) {
        Map<String, List<Product>> bySku = new LinkedHashMap<>();
        Map<String, List<Product>> byName = new LinkedHashMap<>();
        Map<String, List<Product>> byNameAlias = new LinkedHashMap<>();
        Map<String, List<Product>> byBase = new LinkedHashMap<>();
        Map<String, List<Product>> byModel = new LinkedHashMap<>();
        Map<String, List<Product>> byCodeAlias = new LinkedHashMap<>();
        Map<Long, Product> productById = new LinkedHashMap<>();
        Set<String> realSkuKeys = new LinkedHashSet<>();

        for (Product product : products) {
            if (product.getId() != null) {
                productById.put(product.getId(), product);
            }
            String sku = normalizeSku(product.getSku());
            if (!sku.isEmpty()) {
                realSkuKeys.add(sku);
                addUnique(bySku, sku, product);
            }
            String name = normalizeName(product.getName());
            if (!name.isEmpty()) {
                addUnique(byName, name, product);
            }
            String base = baseName(product.getName());
            if (!base.isEmpty() && containsDigit(base)) {
                addUnique(byBase, base, product);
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

        if (aliases != null) {
            for (ProductAvailabilityAlias alias : aliases) {
                if (alias.getProductId() == null || alias.getAliasType() == null) {
                    continue;
                }
                Product product = productById.get(alias.getProductId());
                if (product == null) {
                    continue;
                }
                String value = alias.getNormalizedValue();
                if (value == null || value.isBlank()) {
                    continue;
                }
                switch (alias.getAliasType()) {
                    case SKU -> {
                        if (!realSkuKeys.contains(value)) {
                            addUnique(bySku, value, product);
                        }
                    }
                    case NAME -> addUnique(byNameAlias, value, product);
                    case CODE -> addUnique(byCodeAlias, value, product);
                }
            }
        }

        List<String> keys = new ArrayList<>(bySku.keySet());
        keys.sort(Comparator.comparingInt(String::length).reversed());
        return new Index(bySku, keys, byName, byNameAlias, byBase, byModel, byCodeAlias);
    }

    public Resolution resolveRow(AvailabilityRow row, Index index) {
        return resolve(row.text(), row.article(), index);
    }

    public Resolution resolve(String rawText, Index index) {
        return resolve(rawText, "", index);
    }

    public Resolution resolve(String rawText, String rawArticle, Index index) {
        String text = rawText == null ? "" : rawText.replace('\u00A0', ' ').strip();
        String article = normalizeSku(rawArticle);
        if (text.isEmpty() && article.isEmpty()) {
            return empty();
        }

        if (!article.isEmpty()) {
            Resolution byArticle = resolveByArticle(article, index);
            if (byArticle.isAmbiguous()) {
                return byArticle;
            }
            if (byArticle.isMatched()) {
                Resolution byPrefix = resolveSkuPrefix(text, index);
                if (byPrefix.isMatched()
                        && !sameProduct(byArticle.product(), byPrefix.product())) {
                    Resolution byNameAlias = resolveNameAlias(text, index);
                    if (byNameAlias != null && byNameAlias.isMatched()
                            && (sameProduct(byNameAlias.product(), byArticle.product())
                            || sameProduct(byNameAlias.product(), byPrefix.product()))) {
                        return byNameAlias;
                    }
                    return ambiguous(
                            List.of(byArticle.product(), byPrefix.product()),
                            MatchMethod.ARTICLE);
                }
                return byArticle;
            }
            Resolution byPrefix = resolveSkuPrefix(text, index);
            if (byPrefix.isMatched() || byPrefix.isAmbiguous()) {
                return byPrefix;
            }
            return empty();
        }

        return resolveText(text, index);
    }

    private Resolution resolveText(String text, Index index) {
        Resolution byPrefix = resolveSkuPrefix(text, index);
        if (byPrefix.isMatched() || byPrefix.isAmbiguous()) {
            return byPrefix;
        }

        String normalized = normalizeName(text);
        if (!normalized.isEmpty()) {
            Resolution byName = resolveCandidates(index.byName().get(normalized), MatchMethod.NAME);
            if (byName != null) {
                return byName;
            }
        }
        Resolution byAlias = resolveNameAlias(text, index);
        if (byAlias != null) {
            return byAlias;
        }

        Resolution byCode = resolveCode(text, index);
        if (byCode.isMatched() || byCode.isAmbiguous()) {
            return byCode;
        }

        String base = baseName(text);
        if (!base.isEmpty() && containsDigit(base)) {
            Resolution byBase = resolveCandidates(index.byBase().get(base), MatchMethod.BASE);
            if (byBase != null) {
                return byBase;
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

        return empty();
    }

    private Resolution resolveByArticle(String article, Index index) {
        Resolution resolution = resolveCandidates(index.bySku().get(article), MatchMethod.ARTICLE);
        return resolution == null ? empty() : resolution;
    }

    private Resolution resolveNameAlias(String text, Index index) {
        String normalized = normalizeName(text);
        if (normalized.isEmpty()) {
            return null;
        }
        return resolveCandidates(index.byNameAlias().get(normalized), MatchMethod.ALIAS);
    }

    private Resolution resolveSkuPrefix(String text, Index index) {
        if (text.isEmpty()) {
            return empty();
        }
        String lowerText = normalizeSku(text);
        for (String sku : index.skuKeysLongestFirst()) {
            if (lowerText.startsWith(sku)
                    && (lowerText.length() == sku.length()
                    || Character.isWhitespace(lowerText.charAt(sku.length())))) {
                return resolveCandidates(index.bySku().get(sku), MatchMethod.SKU);
            }
        }
        return empty();
    }

    private Resolution resolveCode(String text, Index index) {
        Set<Product> matched = new LinkedHashSet<>();
        for (String token : extractCodeTokens(text)) {
            List<Product> candidates = index.byCodeAlias().get(normalizeCode(token));
            if (candidates != null) {
                matched.addAll(candidates);
            }
        }
        if (matched.isEmpty()) {
            return empty();
        }
        if (matched.size() == 1) {
            return new Resolution(matched.iterator().next(), MatchMethod.CODE, List.of(), null);
        }
        return ambiguous(new ArrayList<>(matched), MatchMethod.CODE);
    }

    private Resolution resolveCandidates(List<Product> candidates, MatchMethod method) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        if (candidates.size() == 1) {
            return new Resolution(candidates.get(0), method, List.of(), null);
        }
        return ambiguous(candidates, method);
    }

    private boolean sameProduct(Product first, Product second) {
        if (first == second) {
            return true;
        }
        return first.getId() != null && first.getId().equals(second.getId());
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
        return normalizeCode(matcher.group(1) + matcher.group(2));
    }

    public static Set<String> extractCodeTokens(String value) {
        Set<String> result = new LinkedHashSet<>();
        if (value == null || value.isBlank()) {
            return result;
        }
        String model = extractModelCode(value);
        if (model != null) {
            result.add(model);
        }
        Matcher matcher = CODE_TOKEN.matcher(value);
        while (matcher.find()) {
            String token = matcher.group().replaceAll("[._/-]+$", "");
            if (token.isEmpty()) {
                continue;
            }
            String normalized = normalizeCode(token);
            if (normalized.length() < 4) {
                continue;
            }
            if (!hasLetter(normalized) || !containsDigit(normalized)) {
                continue;
            }
            if (DIMENSION_LIKE.matcher(token).matches()
                    || THREAD_LIKE.matcher(token).matches()
                    || SIZE_GRADE_LIKE.matcher(token).matches()
                    || GENERIC_DESCRIPTOR.matcher(token).matches()) {
                continue;
            }
            result.add(token);
        }
        return result;
    }

    private static boolean hasLetter(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLetter(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    public static String normalizeCode(String value) {
        if (value == null) {
            return "";
        }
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
        return upper.replaceAll("[\\s\\-/._]+", "");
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
        String unified = value.replace('\u00A0', ' ')
                .replaceAll("[\\u2010-\\u2015\\u2212]", "-")
                .strip()
                .replaceAll("\\s+", " ");
        return unified.toLowerCase(Locale.ROOT);
    }

    private Resolution ambiguous(List<Product> candidates, MatchMethod method) {
        return new Resolution(null, null, Collections.unmodifiableList(new ArrayList<>(candidates)), method);
    }

    private Resolution empty() {
        return new Resolution(null, null, List.of(), null);
    }
}
