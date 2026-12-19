package ru.fisher.ToolsMarket.supplierimport.attribute;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Общая нормализация имён и единиц характеристик для импорта и сопоставления с атрибутами категории.
 * Курируемые синонимы ограничены реально встречающимися вариантами, без автоматического расширения.
 */
public final class AttributeSynonyms {

    private static final Pattern MAX_WORD = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:max|мах)(?![\\p{L}\\p{N}])");
    private static final Pattern CEE_230V = Pattern.compile("(?iu)cee\\s*230\\s*v");
    private static final Pattern PIPE_SUFFIX = Pattern.compile("\\s*\\|\\s*([^|]+)$");
    private static final Pattern PAREN_UNIT = Pattern.compile("^(.*?)\\s*\\(([^()]+)\\)\\s*$");
    private static final Pattern COMMA_UNIT = Pattern.compile("^(.+),\\s*([^,]+)$");

    private static final Map<String, String> UNIT_ALIASES = Map.ofEntries(
            Map.entry("кг", "кг"),
            Map.entry("г", "г"),
            Map.entry("гр", "гр"),
            Map.entry("мм", "мм"),
            Map.entry("см", "см"),
            Map.entry("м", "м"),
            Map.entry("л", "л"),
            Map.entry("мл", "мл"),
            Map.entry("вт", "Вт"),
            Map.entry("квт", "кВт"),
            Map.entry("в", "В"),
            Map.entry("а", "А"),
            Map.entry("ма", "мА"),
            Map.entry("ач", "Ач"),
            Map.entry("а·ч", "Ач"),
            Map.entry("об/мин", "об/мин"),
            Map.entry("уд/мин", "уд/мин"),
            Map.entry("об/с", "об/с"),
            Map.entry("нм", "Нм"),
            Map.entry("н·м", "Н·м"),
            Map.entry("дж", "Дж"),
            Map.entry("бар", "бар"),
            Map.entry("атм", "атм"),
            Map.entry("л/мин", "л/мин"),
            Map.entry("м³/ч", "м³/ч"),
            Map.entry("м3/ч", "м³/ч"),
            Map.entry("м/с", "м/с"),
            Map.entry("км/ч", "км/ч"),
            Map.entry("дб", "дБ"),
            Map.entry("°", "°"),
            Map.entry("%", "%"),
            Map.entry("шт", "шт"),
            Map.entry("л.с.", "л.с."),
            Map.entry("л.с", "л.с."),
            Map.entry("лс", "л.с."),
            Map.entry("куб.см", "см3"),
            Map.entry("см3", "см3"),
            Map.entry("см³", "см3"),
            Map.entry("гц", "Гц"),
            Map.entry("ч", "ч"),
            Map.entry("мин", "мин"),
            Map.entry("ква", "кВА"),
            Map.entry("кв.а", "кВА"),
            Map.entry("кв·а", "кВА"),
            Map.entry("в.а", "В·А"),
            Map.entry("в·а", "В·А"),
            Map.entry("мм2", "мм²"),
            Map.entry("мм²", "мм²"),
            Map.entry("м2", "м²"),
            Map.entry("м²", "м²")
    );

    private AttributeSynonyms() {
    }

    public record NamesAndUnit(String name, String unit) {
    }

    /**
     * Чистит имя от pipe-суффикса категории и лишних пробелов, затем выносит известную единицу измерения
     * из скобок или после запятой. Явно переданная единица (например, из YML param unit) приоритетнее.
     */
    public static NamesAndUnit parseNameAndUnit(String rawName, String explicitUnit) {
        String name = cleanName(stripPipeSuffix(rawName));
        String explicit = canonicalUnit(explicitUnit);
        if (name.isEmpty()) {
            return new NamesAndUnit("", explicit);
        }

        Matcher paren = PAREN_UNIT.matcher(name);
        Matcher comma = COMMA_UNIT.matcher(name);
        String extracted = null;
        if (paren.matches() && isUnit(paren.group(2))) {
            extracted = canonicalUnit(paren.group(2));
            String base = cleanName(paren.group(1));
            if (explicit == null || foldUnit(explicit).equals(foldUnit(extracted))) {
                return new NamesAndUnit(base, explicit != null ? explicit : extracted);
            }
        } else if (comma.matches() && isUnit(comma.group(2))) {
            extracted = canonicalUnit(comma.group(2));
            String base = cleanName(comma.group(1));
            if (explicit == null || foldUnit(explicit).equals(foldUnit(extracted))) {
                return new NamesAndUnit(base, explicit != null ? explicit : extracted);
            }
        }
        return new NamesAndUnit(name, explicit);
    }

    /** Нормализованное имя без единицы/pipe для сравнения: регистр, ё, пробелы, пунктуация и курируемые синонимы. */
    public static String foldName(String s) {
        if (s == null) {
            return "";
        }
        String text = s.replace('\u00A0', ' ').toLowerCase(Locale.ROOT).replace('ё', 'е');
        text = text.replaceAll("\\s+", " ").trim();
        text = text.replaceAll("\\s*,\\s*", ", ");
        text = text.replaceAll("\\s*\\(\\s*", " (");
        text = text.replaceAll("\\s*\\)", ")");
        text = text.replaceAll("\\s*;\\s*", "; ");
        text = text.replaceAll("\\s*:\\s*", ": ");
        text = text.replaceAll("[\\u2010-\\u2015\\u2212]", "-");
        text = text.replaceAll("\\s*-\\s*", "-");
        text = MAX_WORD.matcher(text).replaceAll("max");
        text = CEE_230V.matcher(text).replaceAll("cee230v");
        return text.replaceAll("\\s+", " ").trim();
    }

    /** Каноническая единица для отображения; неизвестные единицы сохраняются как есть (без внешних скобок и звёздочки). */
    public static String canonicalUnit(String raw) {
        String cleaned = cleanUnitCandidate(raw);
        if (cleaned.isEmpty()) {
            return null;
        }
        return UNIT_ALIASES.getOrDefault(unitLookupKey(cleaned), cleaned);
    }

    /** Ключ единицы для сравнения: канонический алиас в нижнем регистре. */
    public static String foldUnit(String raw) {
        String canonical = canonicalUnit(raw);
        return canonical == null ? "" : foldName(canonical);
    }

    public static boolean isUnit(String raw) {
        String cleaned = cleanUnitCandidate(raw);
        return !cleaned.isEmpty() && UNIT_ALIASES.containsKey(unitLookupKey(cleaned));
    }

    /** Убирает хвост «| <категория>» (с пробелом или без); одиночный/пустой хвост и единицу не трогает. */
    public static String stripPipeSuffix(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\u00A0', ' ');
        Matcher matcher = PIPE_SUFFIX.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        String tail = matcher.group(1).trim();
        if (tail.isEmpty() || isUnit(tail)) {
            return text;
        }
        return text.substring(0, matcher.start());
    }

    public static String cleanName(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        return text.endsWith(":") ? text.substring(0, text.length() - 1).trim() : text;
    }

    private static String cleanUnitCandidate(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        while (text.length() > 1 && text.startsWith("(") && text.endsWith(")")) {
            text = text.substring(1, text.length() - 1).trim();
        }
        return text.replace("*", "").trim();
    }

    private static String unitLookupKey(String cleaned) {
        return cleaned.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", "");
    }
}
