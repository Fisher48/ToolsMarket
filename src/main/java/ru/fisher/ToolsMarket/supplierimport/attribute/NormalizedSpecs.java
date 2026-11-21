package ru.fisher.ToolsMarket.supplierimport.attribute;

import ru.fisher.ToolsMarket.supplierimport.model.SpecValue;

import java.util.List;

/**
 * Результат нормализации характеристик.
 *
 * @param specs            значения для атрибутов категории
 * @param extraDescription текст, который не является характеристикой (маркетинг, очень длинные значения); может быть пустым
 */
public record NormalizedSpecs(List<SpecValue> specs, String extraDescription) {
}
