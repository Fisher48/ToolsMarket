package ru.fisher.ToolsMarket.supplierimport.attribute;

import ru.fisher.ToolsMarket.models.Attribute;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ищет среди атрибутов категории тот, под который ложится характеристика с сайта поставщика.
 * Регистр, «ё», пробелы, пунктуация и курируемые синонимы не важны. Единицы сравниваются по алиасам
 * и без внешних скобок/звёздочки: «А*ч», «Ач» и «(Ач)» — одна и та же единица. Порядок поиска:
 * <ol>
 *   <li>совпали нормализованные имя и единица;</li>
 *   <li>единица записана в имени существующего атрибута: «Вес, кг», «Вес (кг)» или «Габариты (ДхШхВ, см)»;</li>
 *   <li>имя совпало, а единица есть только у одной стороны.</li>
 * </ol>
 * Если у обеих сторон единицы разные («Мощность, Вт» и «Мощность, л.с.»), это разные атрибуты.
 */
public final class AttributeMatcher {

    private static final Pattern COMMA_SUFFIX = Pattern.compile("^(.+?),\\s*([^,()]+)$");
    private static final Pattern PAREN_SUFFIX = Pattern.compile("^(.+?)\\s*\\(([^()]+)\\)$");

    private AttributeMatcher() {
    }

    public static Optional<Attribute> find(List<Attribute> existing, String name, String unit) {
        if (existing == null || existing.isEmpty() || name == null || name.isBlank()) {
            return Optional.empty();
        }
        NameAndUnit incoming = decompose(fold(name), foldUnit(unit));
        if (incoming.name().isEmpty()) {
            return Optional.empty();
        }

        for (Attribute attribute : existing) {
            NameAndUnit candidate = decomposeAttribute(attribute);
            if (candidate.name().equals(incoming.name()) && candidate.unit().equals(incoming.unit())) {
                return Optional.of(attribute);
            }
        }
        for (Attribute attribute : existing) {
            NameAndUnit candidate = decomposeAttribute(attribute);
            if (candidate.name().equals(incoming.name())
                    && (candidate.unit().isEmpty() || incoming.unit().isEmpty())) {
                return Optional.of(attribute);
            }
        }
        return Optional.empty();
    }

    private static NameAndUnit decomposeAttribute(Attribute attribute) {
        if (attribute == null) {
            return new NameAndUnit("", "");
        }
        return decompose(fold(attribute.getName()), foldUnit(attribute.getUnit()));
    }

    private static NameAndUnit decompose(String foldedName, String foldedUnit) {
        Embedded embedded = decomposeEmbedded(foldedName);
        if (embedded != null) {
            if (foldedUnit.isEmpty() || embedded.unit().equals(foldedUnit)) {
                return new NameAndUnit(embedded.name(), foldedUnit.isEmpty() ? embedded.unit() : foldedUnit);
            }
        }
        return new NameAndUnit(foldedName, foldedUnit);
    }

    /**
     * Разбирает имя с уже встроенной единицей: «Вес, кг», «Вес (кг)» и вложенный вариант
     * «Габариты в упаковке (ДхШхВ, см)» → имя без суффикса + единица.
     */
    private static Embedded decomposeEmbedded(String foldedName) {
        int open = foldedName.lastIndexOf('(');
        int close = foldedName.lastIndexOf(')');
        if (open >= 0 && close == foldedName.length() - 1 && open < close) {
            String inside = foldedName.substring(open + 1, close).trim();
            int comma = inside.lastIndexOf(',');
            if (comma > 0) {
                String tail = inside.substring(comma + 1).trim();
                if (AttributeSynonyms.isUnit(tail)) {
                    String before = inside.substring(0, comma).trim();
                    String base = foldedName.substring(0, open + 1) + before + ")";
                    return new Embedded(base, foldUnit(tail));
                }
            }
        }

        Matcher comma = COMMA_SUFFIX.matcher(foldedName);
        if (comma.matches() && AttributeSynonyms.isUnit(comma.group(2))) {
            return new Embedded(comma.group(1).trim(), foldUnit(comma.group(2)));
        }

        Matcher paren = PAREN_SUFFIX.matcher(foldedName);
        if (paren.matches() && AttributeSynonyms.isUnit(paren.group(2))) {
            return new Embedded(paren.group(1).trim(), foldUnit(paren.group(2)));
        }
        return null;
    }

    private record Embedded(String name, String unit) {
    }

    private record NameAndUnit(String name, String unit) {
    }

    static String fold(String s) {
        return AttributeSynonyms.foldName(s);
    }

    static String foldUnit(String s) {
        return AttributeSynonyms.foldUnit(s);
    }
}
