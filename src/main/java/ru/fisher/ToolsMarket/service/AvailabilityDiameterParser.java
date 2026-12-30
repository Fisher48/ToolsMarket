package ru.fisher.ToolsMarket.service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AvailabilityDiameterParser {

    private static final String MARKER =
            "(?:(?<![\\p{L}\\p{N}])[dдф](?![\\p{L}\\p{N}])"
                    + "|(?<![\\p{L}\\p{N}])(?:диаметр|диам)\\.?(?![\\p{L}\\p{N}])"
                    + "|[ø⌀∅])";

    private static final Pattern DIAMETER_PATTERN = Pattern.compile(
            "(?iu)" + MARKER
                    + "(?:\\s*[=:]\\s*|\\s+|\\s*(?:реза|отверстия)(?![\\p{L}\\p{N}])\\s*)*"
                    + "(\\d+(?:[.,]\\s?\\d+)?)");

    private static final Pattern RANGE_OR_LIST_SUFFIX =
            Pattern.compile("^\\s*(?:[-–—/]\\s*\\d|,\\s*\\d)");

    private AvailabilityDiameterParser() {
    }

    static Optional<BigDecimal> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = DIAMETER_PATTERN.matcher(value);
        BigDecimal result = null;
        Set<String> distinct = new HashSet<>();
        while (matcher.find()) {
            if (RANGE_OR_LIST_SUFFIX.matcher(value.substring(matcher.end())).find()) {
                return Optional.empty();
            }
            String raw = matcher.group(1).replace(',', '.').replaceAll("\\s+", "");
            BigDecimal diameter = new BigDecimal(raw);
            String canonical = diameter.stripTrailingZeros().toPlainString();
            distinct.add(canonical);
            if (distinct.size() > 1) {
                return Optional.empty();
            }
            if (result == null) {
                result = diameter;
            }
        }
        return Optional.ofNullable(result);
    }
}
