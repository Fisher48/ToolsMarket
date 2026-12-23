package ru.fisher.ToolsMarket.supplierimport.source;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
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
 * Ищет SKU по названию строки в фиде hanskonner.ru. Фид содержит Hanskonner, Sturm! и Энергомаш
 * с теми же названиями, что в Excel-списке, поэтому для строк без артикула он даёт надёжный SKU,
 * по которому уже можно взять карточку на нужном сайте.
 */
@Component
public class SupplierNameResolver {

    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+(?:[.,x][\\p{L}\\p{N}]+)*");
    private static final Pattern NUMERIC = Pattern.compile("\\d+(?:[.,]\\d+)?(?:x\\d+(?:[.,]\\d+)?)*");
    private static final Pattern NUMBER_WITH_UNIT = Pattern.compile(
            "^(\\d+(?:[.,]\\d+)?(?:x\\d+(?:[.,]\\d+)?)*)(?:мм|см|кг|гр|г|мл|л|вт|квт|в|а|ач|шт|об|мин|нм|дж|бар|гц|м|dpi|mm|cm|kg|w|v|a|l)$");
    private static final Pattern ADJECTIVE_ENDING = Pattern.compile(
            "(?:ированное|ированная|ированные|ированный|ыми|ими|ого|его|ому|ему|ых|их|ым|им|ая|ое|ые|ий|ый|ой|ем|ом|ей|ою|ею|ах|ях|ие)$");
    private static final Set<String> BRAND_WORDS = Set.of(
            "sturm", "hanskonner", "hans", "энергомаш", "союз");
    private static final double MIN_WORD_COVERAGE = 0.6;
    private static final int MAX_AMBIGUOUS = 5;

    public record Resolution(String sku, List<String> candidates) {
        public static Resolution none() {
            return new Resolution(null, List.of());
        }

        public static Resolution matched(String sku) {
            return new Resolution(sku, List.of(sku));
        }

        public static Resolution ambiguous(List<String> skus) {
            return new Resolution(null, List.copyOf(skus));
        }

        public boolean unique() {
            return sku != null;
        }

        public boolean ambiguous() {
            return sku == null && !candidates.isEmpty();
        }
    }

    private record Alias(String key, Set<String> tokens) {
    }

    private record Entry(String sku, String brand, List<Alias> aliases, Set<String> skuTokens) {
    }

    private record Index(List<Entry> entries) {
    }

    private record Candidate(Entry entry, int coveredWords, int coveredAll) {
    }

    private final HanskonnerCatalog catalog;
    private volatile Index index;

    public SupplierNameResolver(HanskonnerCatalog catalog) {
        this.catalog = catalog;
    }

    public Resolution resolve(Route route, String nameText) throws IOException {
        Set<String> allowedBrands = allowedBrands(route, nameText);
        if (allowedBrands.isEmpty() || nameText == null || nameText.isBlank()) {
            return Resolution.none();
        }
        List<String> queryTokens = tokens(nameText, null);
        if (queryTokens.isEmpty()) {
            return Resolution.none();
        }
        Index loaded = index();
        if (loaded == null) {
            return Resolution.none();
        }
        String queryKey = String.join(" ", queryTokens);
        List<Entry> allowed = loaded.entries().stream()
                .filter(e -> allowedBrands.contains(e.brand()))
                .toList();

        List<String> exact = new ArrayList<>();
        for (Entry entry : allowed) {
            if (entry.aliases().stream().anyMatch(a -> a.key().equals(queryKey))) {
                exact.add(entry.sku());
            }
        }
        if (!exact.isEmpty()) {
            return uniqueOrAmbiguous(exact);
        }

        List<String> numeric = queryTokens.stream().filter(t -> containsDigit(t)).toList();
        List<String> words = queryTokens.stream().filter(t -> !containsDigit(t)).toList();
        List<Candidate> candidates = new ArrayList<>();
        for (Entry entry : allowed) {
            Candidate best = bestCandidate(entry, numeric, words, queryTokens);
            if (best != null) {
                candidates.add(best);
            }
        }
        if (candidates.isEmpty()) {
            return Resolution.none();
        }
        candidates.sort(Comparator.comparingInt(Candidate::coveredWords)
                .thenComparingInt(Candidate::coveredAll)
                .reversed());
        Candidate top = candidates.get(0);
        List<String> winners = candidates.stream()
                .filter(c -> c.coveredWords() == top.coveredWords() && c.coveredAll() == top.coveredAll())
                .map(c -> c.entry().sku())
                .distinct()
                .toList();
        return uniqueOrAmbiguous(winners);
    }

    private Index index() throws IOException {
        Index loaded = index;
        if (loaded != null) {
            return loaded;
        }
        synchronized (this) {
            loaded = index;
            if (loaded == null) {
                List<Entry> entries = new ArrayList<>();
                for (HanskonnerCatalog.CatalogProduct product : catalog.products()) {
                    List<Alias> aliases = new ArrayList<>();
                    Set<String> seenKeys = new LinkedHashSet<>();
                    List<String> names = product.nameAliases();
                    if (names == null || names.isEmpty()) {
                        names = List.of(product.name() == null ? "" : product.name());
                    }
                    for (String name : names) {
                        List<String> aliasTokens = tokens(name, product.sku());
                        if (aliasTokens.isEmpty()) {
                            continue;
                        }
                        String key = String.join(" ", aliasTokens);
                        if (seenKeys.add(key)) {
                            aliases.add(new Alias(key, new LinkedHashSet<>(aliasTokens)));
                        }
                    }
                    if (aliases.isEmpty()) {
                        continue;
                    }
                    Set<String> skuTokens = new LinkedHashSet<>(tokens(product.sku(), null));
                    entries.add(new Entry(product.sku(), normalizeBrand(product.brand()), aliases, skuTokens));
                }
                loaded = new Index(List.copyOf(entries));
                index = loaded;
            }
            return loaded;
        }
    }

    private static Candidate bestCandidate(Entry entry, List<String> numeric, List<String> words,
                                           List<String> all) {
        Candidate best = null;
        for (Alias alias : entry.aliases()) {
            Set<String> card = new LinkedHashSet<>(alias.tokens());
            card.addAll(entry.skuTokens());
            if (!coversAll(card, numeric)) {
                continue;
            }
            int coveredWords = coverage(card, words);
            if (!words.isEmpty() && coveredWords < Math.ceil(words.size() * MIN_WORD_COVERAGE)) {
                continue;
            }
            int coveredAll = coverage(card, all);
            Candidate candidate = new Candidate(entry, coveredWords, coveredAll);
            if (best == null || candidate.coveredWords() > best.coveredWords()
                    || (candidate.coveredWords() == best.coveredWords()
                    && candidate.coveredAll() > best.coveredAll())) {
                best = candidate;
            }
        }
        return best;
    }

    private static Resolution uniqueOrAmbiguous(List<String> skus) {
        List<String> distinct = skus.stream().filter(s -> s != null && !s.isBlank()).distinct().toList();
        if (distinct.isEmpty()) {
            return Resolution.none();
        }
        if (distinct.size() == 1) {
            return Resolution.matched(distinct.get(0));
        }
        return Resolution.ambiguous(distinct.size() > MAX_AMBIGUOUS ? distinct.subList(0, MAX_AMBIGUOUS) : distinct);
    }

    private static Set<String> allowedBrands(Route route, String nameText) {
        if (route == Route.HANSKONNER) {
            return Set.of("hanskonner");
        }
        if (route == Route.STURM) {
            String lower = nameText == null ? "" : nameText.toLowerCase(Locale.ROOT).replace('ё', 'е');
            if (lower.contains("энергомаш")) {
                return Set.of("энергомаш");
            }
            if (lower.contains("sturm")) {
                return Set.of("sturm");
            }
            return Set.of("sturm", "энергомаш");
        }
        return Set.of();
    }

    static String normalizeBrand(String brand) {
        if (brand == null) {
            return "";
        }
        return brand.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static List<String> tokens(String text, String skuToStrip) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String prepared = text.trim();
        if (skuToStrip != null && !skuToStrip.isBlank()) {
            prepared = stripLeadingSku(prepared, skuToStrip);
        }
        prepared = HitMatcher.stripPackaging(prepared)
                .toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replace('х', 'x');
        Matcher matcher = TOKEN.matcher(prepared);
        List<String> result = new ArrayList<>();
        while (matcher.find()) {
            String token = normalizeToken(matcher.group());
            if (token.isEmpty() || BRAND_WORDS.contains(token)) {
                continue;
            }
            if (!containsDigit(token)) {
                token = stem(token);
            }
            if (token.length() >= 2 && !result.contains(token)) {
                result.add(token);
            }
        }
        return result;
    }

    private static String stripLeadingSku(String name, String sku) {
        String[] nameParts = name.trim().split("\\s+");
        String[] skuParts = sku.trim().split("\\s+");
        if (nameParts.length < skuParts.length || skuParts.length == 0) {
            return name;
        }
        for (int i = 0; i < skuParts.length; i++) {
            if (!tokenKey(nameParts[i]).equals(tokenKey(skuParts[i]))) {
                return name;
            }
        }
        return String.join(" ", java.util.Arrays.copyOfRange(nameParts, skuParts.length, nameParts.length));
    }

    private static String tokenKey(String token) {
        return token == null ? "" : token.toLowerCase(Locale.ROOT).replace('ё', 'е')
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static String normalizeToken(String raw) {
        String token = raw.toLowerCase(Locale.ROOT).replace('ё', 'е');
        Matcher withUnit = NUMBER_WITH_UNIT.matcher(token);
        if (withUnit.matches()) {
            token = withUnit.group(1);
        }
        if (NUMERIC.matcher(token).matches()) {
            String[] parts = token.split("x");
            List<String> normalized = new ArrayList<>(parts.length);
            for (String part : parts) {
                try {
                    normalized.add(new BigDecimal(part.replace(',', '.')).stripTrailingZeros().toPlainString());
                } catch (NumberFormatException e) {
                    normalized.add(part);
                }
            }
            return String.join("x", normalized);
        }
        return token;
    }

    private static String stem(String token) {
        Matcher matcher = ADJECTIVE_ENDING.matcher(token);
        if (matcher.find() && token.length() - matcher.group().length() >= 4) {
            return token.substring(0, token.length() - matcher.group().length());
        }
        return token;
    }

    private static boolean containsDigit(String token) {
        for (int i = 0; i < token.length(); i++) {
            if (Character.isDigit(token.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean coversAll(Set<String> card, List<String> tokens) {
        for (String token : tokens) {
            if (!covers(card, token)) {
                return false;
            }
        }
        return true;
    }

    private static int coverage(Set<String> card, List<String> tokens) {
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
}
