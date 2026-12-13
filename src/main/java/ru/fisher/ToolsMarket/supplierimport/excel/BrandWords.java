package ru.fisher.ToolsMarket.supplierimport.excel;

import java.util.regex.Pattern;

final class BrandWords {

    private static final Pattern BRAND = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:sturm!?|hanskonner|hans|энергомаш|союз|stavr|ставр|kraton|кратон|"
                    + "brait|брайт|bohrer|mostek|mos\\s*tek|ritter|onemoto|number\\s*one|industrial|№\\s*1|teh|тен|"
                    + "forza|форза|силач|gramex|грамекс|полесад|damento|даменто|grassman|грассман|hoztorgr|хозторг|"
                    + "варяг|varyag)"
                    + "(?![\\p{L}\\p{N}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private BrandWords() {
    }

    static String strip(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String cleaned = BRAND.matcher(value)
                .replaceAll(" ")
                .replaceAll("\\s+", " ")
                .replaceAll("^[,;:]+|[,;:]+$", "")
                .trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.chars().noneMatch(Character::isLetter)) {
            return value.trim();
        }
        return cleaned;
    }
}
