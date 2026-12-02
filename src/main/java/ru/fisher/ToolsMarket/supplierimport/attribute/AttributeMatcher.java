package ru.fisher.ToolsMarket.supplierimport.attribute;

import ru.fisher.ToolsMarket.models.Attribute;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Ищет среди атрибутов категории тот, под который ложится характеристика с сайта поставщика.
 * Регистр, «ё» и лишние пробелы не важны. Единицы сравниваются без внешних скобок и звёздочки:
 * «А*ч», «Ач» и «(Ач)» — одна и та же единица. Порядок поиска, от строгого к мягкому:
 * <ol>
 *   <li>совпали имя и единица;</li>
 *   <li>единица записана в имени существующего атрибута: «Вес, кг» или «Вес (кг)»;</li>
 *   <li>имя совпало, а единица есть только у одной стороны.</li>
 * </ol>
 * Если у обеих сторон единицы разные («Мощность, Вт» и «Мощность, л.с.»), это разные атрибуты.
 */
public final class AttributeMatcher {

    private AttributeMatcher() {
    }

    public static Optional<Attribute> find(List<Attribute> existing, String name, String unit) {
        if (existing == null || existing.isEmpty() || name == null || name.isBlank()) {
            return Optional.empty();
        }
        String nameKey = fold(name);
        String unitKey = foldUnit(unit);

        for (Attribute a : existing) {
            if (fold(a.getName()).equals(nameKey) && foldUnit(a.getUnit()).equals(unitKey)) {
                return Optional.of(a);
            }
        }
        if (!unitKey.isEmpty()) {
            String withComma = nameKey + ", " + unitKey;
            String withParens = nameKey + " (" + unitKey + ")";
            for (Attribute a : existing) {
                String existingName = fold(a.getName());
                if (existingName.equals(withComma) || existingName.equals(withParens)) {
                    return Optional.of(a);
                }
            }
        }
        for (Attribute a : existing) {
            if (fold(a.getName()).equals(nameKey) && (foldUnit(a.getUnit()).isEmpty() || unitKey.isEmpty())) {
                return Optional.of(a);
            }
        }
        return Optional.empty();
    }

    static String fold(String s) {
        if (s == null) {
            return "";
        }
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
    }

    static String foldUnit(String s) {
        String folded = fold(s);
        while (folded.length() > 1 && folded.startsWith("(") && folded.endsWith(")")) {
            folded = folded.substring(1, folded.length() - 1).trim();
        }
        return folded.replace("*", "").replaceAll("\\s+", " ").trim();
    }
}
