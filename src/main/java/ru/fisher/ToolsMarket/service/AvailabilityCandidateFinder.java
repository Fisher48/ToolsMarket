package ru.fisher.ToolsMarket.service;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.models.Product;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Подбор похожих товаров для несопоставленных строк. Ничего не применяет:
 * результаты показываются администратору как кандидаты для ручного выбора.
 */
@Component
public class AvailabilityCandidateFinder {

    private static final int MAX_POSTING_SIZE = 400;
    private static final int MIN_SHARED_TOKENS = 2;
    private static final int MIN_SCORE_PERCENT = 50;
    private static final int DEFAULT_LIMIT = 3;

    private static final Set<String> STOP_TOKENS = Set.of(
            "и", "в", "с", "по", "для", "на", "от", "до", "из", "под", "при", "или", "не", "без",
            "мм", "см", "м", "шт", "уп", "упак", "упаковка", "сталь", "стали", "металл", "металла",
            "цвет", "серия", "модель", "тип", "товар"
    );

    public record ScoredCandidate(Product product, int scorePercent) {
    }

    public record Index(Map<String, List<Product>> byToken) {
    }

    public Index buildIndex(Collection<Product> products) {
        Map<String, List<Product>> byToken = new LinkedHashMap<>();
        for (Product product : products) {
            for (String token : tokenize(product.getName())) {
                byToken.computeIfAbsent(token, key -> new ArrayList<>()).add(product);
            }
        }
        return new Index(byToken);
    }

    public List<ScoredCandidate> findSimilar(String text, Index index) {
        return findSimilar(text, index, DEFAULT_LIMIT);
    }

    public List<ScoredCandidate> findSimilar(String text, Index index, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        Set<String> rowTokens = tokenize(text);
        if (rowTokens.isEmpty()) {
            return List.of();
        }

        Map<Product, Integer> retrieved = new LinkedHashMap<>();
        for (String token : rowTokens) {
            List<Product> postings = index.byToken().get(token);
            if (postings == null || postings.size() > MAX_POSTING_SIZE) {
                continue;
            }
            for (Product product : postings) {
                retrieved.merge(product, 1, Integer::sum);
            }
        }

        Optional<BigDecimal> rowDiameter = AvailabilityDiameterParser.parse(text);
        List<ScoredCandidate> scored = new ArrayList<>();
        for (Product product : retrieved.keySet()) {
            Set<String> productTokens = tokenize(product.getName());
            int shared = 0;
            for (String token : rowTokens) {
                if (productTokens.contains(token)) {
                    shared++;
                }
            }
            if (shared < MIN_SHARED_TOKENS) {
                continue;
            }
            double denominator = rowTokens.size() + productTokens.size();
            if (denominator == 0) {
                continue;
            }
            int scorePercent = (int) Math.round(200.0 * shared / denominator);
            if (scorePercent < MIN_SCORE_PERCENT) {
                continue;
            }
            if (rowDiameter.isPresent()) {
                Optional<BigDecimal> productDiameter = AvailabilityDiameterParser.parse(product.getName());
                if (productDiameter.isPresent()
                        && rowDiameter.get().compareTo(productDiameter.get()) != 0) {
                    continue;
                }
            }
            scored.add(new ScoredCandidate(product, scorePercent));
        }

        scored.sort(Comparator
                .comparingInt(ScoredCandidate::scorePercent).reversed()
                .thenComparing(candidate -> candidate.product().getId(),
                        Comparator.nullsLast(Long::compareTo)));
        if (scored.size() > limit) {
            return List.copyOf(scored.subList(0, limit));
        }
        return List.copyOf(scored);
    }

    static Set<String> tokenize(String value) {
        String normalized = AvailabilityRowMatcher.normalizeName(value);
        if (normalized.isEmpty()) {
            return Set.of();
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (String token : normalized.split(" ")) {
            if (token.length() >= 2 && !STOP_TOKENS.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }
}
