package ru.fisher.ToolsMarket.supplierimport.attribute;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.SpecValue;
import ru.fisher.ToolsMarket.supplierimport.source.RawSpec;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Приводит характеристики с сайта поставщика к виду «имя / единица / значение» для атрибутов категории.
 * Единица выносится из названия только если это действительно единица измерения:
 * «Масса нетто (… ) (кг)» даёт единицу «кг», а «Габариты в упаковке (ДхШхВ, см)» остаётся как есть.
 */
@Component
public class SpecNormalizer {

    static final int MAX_NAME_LENGTH = 255;
    static final int MAX_VALUE_LENGTH = 1024;

    // Служебные поля поставщика (логистика, учёт, маркетплейсы): покупателю они не нужны.
    // Сравнение по началу имени, регистр и «ё» не важны: «Ближайшее поступление (1)» тоже отсекается.
    private static final List<String> SERVICE_PREFIXES = List.of(
            "ближайшее поступление", "дата создания", "артикул", "код товара", "штрихкод", "основной штрихкод",
            "ean", "код тн вэд", "путь к сертификату", "количество на паллете", "актуальная сезонность");
    // Служебные поля, где важно точное имя, а не начало (иначе отсеялся бы «Вид упаковки»).
    private static final List<String> SERVICE_CONTAINS = List.of("(для wb)", "(для ozon)");

    // Параметры, которые по сути являются описанием: переносим в описание товара, как YmlOfferImporter.
    private static final Set<String> DESCRIPTION_NAMES = Set.of("комплектация и преимущества");

    private static final Set<String> UNITS = Set.of(
            "кг", "г", "гр", "мм", "см", "м", "л", "мл", "вт", "квт", "в", "а", "а·ч", "ач", "об/мин", "уд/мин",
            "нм", "дж", "бар", "атм", "л/мин", "м³/ч", "м3/ч", "дб", "°", "%", "шт", "л.с.", "куб.см", "см³",
            "гц", "ч", "мин");

    private static final Pattern PAREN_UNIT = Pattern.compile("^(.*?)\\s*\\(([^()]+)\\)\\s*$");
    private static final Pattern COMMA_UNIT = Pattern.compile("^(.+),\\s*([^,]+)$");

    public NormalizedSpecs normalize(List<RawSpec> raw) {
        List<SpecValue> specs = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        StringBuilder extra = new StringBuilder();

        for (RawSpec spec : raw == null ? List.<RawSpec>of() : raw) {
            String name = clean(spec.name());
            String value = clean(spec.value());
            if (name.isEmpty() || value.isEmpty() || isService(name)) {
                continue;
            }
            if (DESCRIPTION_NAMES.contains(fold(name)) || value.length() > MAX_VALUE_LENGTH) {
                if (extra.length() > 0) {
                    extra.append("\n\n");
                }
                extra.append(name).append(":\n").append(value);
                continue;
            }

            String unit = null;
            Matcher paren = PAREN_UNIT.matcher(name);
            Matcher comma = COMMA_UNIT.matcher(name);
            if (paren.matches() && isUnit(paren.group(2))) {
                name = paren.group(1).trim();
                unit = paren.group(2).trim();
            } else if (comma.matches() && isUnit(comma.group(2))) {
                name = comma.group(1).trim();
                unit = comma.group(2).trim();
            }
            if (name.isEmpty()) {
                continue;
            }
            name = truncate(name, MAX_NAME_LENGTH);

            // Повтор имени в одной карточке (в YML-фидах бывает «Мощность» в лс и в Вт): второе получает суффикс.
            String key = fold(name);
            if (!usedNames.add(key)) {
                String alternative = unit != null ? name + " (" + unit + ")" : name + " (доп.)";
                if (!usedNames.add(fold(alternative))) {
                    continue;
                }
                name = truncate(alternative, MAX_NAME_LENGTH);
            }
            specs.add(new SpecValue(name, unit, value));
        }
        return new NormalizedSpecs(specs, extra.toString());
    }

    private static boolean isService(String name) {
        String folded = fold(name);
        for (String prefix : SERVICE_PREFIXES) {
            if (folded.startsWith(prefix)) {
                return true;
            }
        }
        for (String part : SERVICE_CONTAINS) {
            if (folded.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isUnit(String candidate) {
        return UNITS.contains(fold(candidate));
    }

    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        String text = s.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        return text.endsWith(":") ? text.substring(0, text.length() - 1).trim() : text;
    }

    private static String fold(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').trim();
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
