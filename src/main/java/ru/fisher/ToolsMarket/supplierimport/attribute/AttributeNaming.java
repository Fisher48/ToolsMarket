package ru.fisher.ToolsMarket.supplierimport.attribute;

import ru.fisher.ToolsMarket.models.Attribute;

import java.util.List;

/**
 * Единое формирование имени атрибута при создании нового: remap и импорт не должны расходиться.
 */
public final class AttributeNaming {

    private AttributeNaming() {
    }

    /** «Габариты (ДхШхВ, см)»: единица в скобках не дублируется. */
    public static String withUnit(String name, String unit) {
        if (unit == null || unit.isBlank()) {
            return name;
        }
        return unit.startsWith("(") && unit.endsWith(")")
                ? name + " " + unit
                : name + " (" + unit + ")";
    }

    /**
     * Не даёт создать второй атрибут с тем же нормализованным именем в категории:
     * при совпадении имени и непустой единице добавляет единицу в скобках.
     */
    public static String uniqueName(List<Attribute> existing, String name, String unit) {
        String trimmedName = name == null ? "" : name.trim();
        String normalizedUnit = unit == null || unit.isBlank() ? null : unit.trim();
        String foldedName = AttributeMatcher.fold(trimmedName);
        boolean sameNameExists = existing != null && existing.stream()
                .anyMatch(a -> a != null && foldedName.equals(AttributeMatcher.fold(a.getName())));
        return sameNameExists && normalizedUnit != null
                ? withUnit(trimmedName, normalizedUnit)
                : trimmedName;
    }
}
