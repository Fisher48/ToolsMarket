package ru.fisher.ToolsMarket.supplierimport.excel;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разбор строки списка: стоп-слова, артикул/модель, маршрут по бренду.
 * Чистая логика без обращений к БД и сети.
 */
@Component
public class RowClassifier {

    // ---------- Стоп-слова ----------
    // Проверяется ТИП товара (первое слово названия после артикула), а не подстрока:
    // «Дрель шуруповерт» и «Мотоблок ... редуктор-алюм» пропускать нельзя.
    // Паттерны сравниваются с целым словом: «шуруп» ловит «шурупы», но не «шуруповерт».
    private static final List<Pattern> STOP_WORDS = List.of(
            stop("саморез(?:ы|а|ов|ам|ами)?"),
            stop("уголок|уголка|уголки|уголков"),
            stop("стартер(?:ы|а|ов)?"),
            stop("шарик(?:и|а|ов)?"),
            stop("шуруп(?:ы|а|ов)?"),
            stop("щетк(?:а|и|е|у|ой|ами)"),
            stop("якорь|якоря|якорей"),
            stop("фильтр(?:ы|а|ов)?"),
            stop("ствол(?:ы|а|ов)?"),
            stop("статор(?:ы|а|ов)?"),
            stop("сальник(?:и|а|ов)?"),
            stop("редуктор(?:ы|а|ов)?"),
            stop("ротор(?:ы|а|ов)?"),
            stop("пластин(?:а|ы|е|у|ой)"),
            stop("дюбел(?:ь|я|и|ей)"),
            stop("гвозд(?:ь|я|и|ей)"),
            stop("втулк(?:а|и|е|у|ой)"),
            stop("анкер(?:ы|а|ов)?")
    );

    // «Запчастные» слова: если название начинается с такого слова и дальше есть стоп-слово
    // («СОБАЧКА СТАРТЕРА», «КОРПУС РЕДУКТОРА»), это запчасть. Сравнение по началу слова.
    private static final List<String> PART_WORD_PREFIXES = List.of(
            "собачк", "корпус", "гофр", "крышк", "шестерн", "подшипник", "пружин",
            "держател", "прокладк", "кольц", "колпачк", "патрубок", "патрубк", "шайб",
            "гайк", "болт", "кожух", "рукоятк", "шток", "поршен", "поршн", "клапан",
            "вкладыш", "муфт", "шкив", "ремень", "ремн", "трос", "прокладок");
    // Короткие слова, которые нельзя сравнивать по началу («вал» ловил бы «валик», «ось» — «осветитель»).
    private static final List<String> PART_WORDS_EXACT = List.of("вал", "вала", "ось", "оси");

    // ---------- Маршрутизация ----------
    private static final Pattern STURM_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:sturm|hans|энергомаш|союз)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern STURM_SKU = Pattern.compile("^(?:HK\\d.*|\\d{4}-\\d{2}-.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern STAVR_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:stavr|ставр)(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // Именно латинское «TEH» отдельным словом: «ВАРТЕХ» и «Сибртех» — другие бренды.
    private static final Pattern TEH_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])TEH(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE);
    private static final Pattern KRATON_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:kraton|кратон)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern BRAIT_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:brait|брайт)(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern BOHRER_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])bohrer", Pattern.CASE_INSENSITIVE);

    // ---------- Артикул и модель ----------
    private static final int MIN_SKU_LENGTH = 4;
    private static final int MAX_MODELS = 5;
    // Токен «число + единица» (600г, 125мм, 1800Вт) — это не артикул.
    private static final Pattern NUMBER_WITH_UNIT = Pattern.compile(
            "^\\d+(?:[.,]\\d+)?(?:мм|см|м|кг|гр|г|л|мл|вт|квт|в|а|ач|шт|об|мин|нм|дж|бар|гц|dpi|mm|cm|kg|w|v|a|l)\\.?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // Модель: латинский префикс 1–5 букв, необязательный пробел/дефис, затем цифра (ST 1000, SID 750-13Q, ECC-3500-350).
    private static final Pattern MODEL = Pattern.compile(
            "(?<![\\p{L}\\p{N}])[A-Za-z]{1,5}[ -]?\\d[A-Za-z0-9./\\-]*");
    private static final Pattern FIRST_CYRILLIC_WORD = Pattern.compile("\\p{IsCyrillic}+");

    public RowCandidate classify(ExcelRow row) {
        return classify(row.rowNum(), row.text());
    }

    public RowCandidate classify(int rowNum, String text) {
        String raw = text == null ? "" : text.trim();
        String[] tokens = raw.isEmpty() ? new String[0] : raw.split("\\s+");

        String sku = null;
        int nameStart = 0;
        if (tokens.length > 0 && looksLikeSku(tokens[0])) {
            sku = trimPunctuation(tokens[0]);
            nameStart = 1;
            // Служебный токен после артикула («1041-05-12 rus Насадка…») в название не берём.
            if (tokens.length > 1 && tokens[1].equalsIgnoreCase("rus")) {
                nameStart = 2;
            }
        }
        String nameText = String.join(" ", java.util.Arrays.copyOfRange(tokens, nameStart, tokens.length));

        Route route = detectRoute(raw, sku);
        ImportItemStatus status = detectStatus(nameText);
        List<String> models = sku == null ? extractModels(nameText) : List.of();

        return new RowCandidate(rowNum, raw, sku, models, nameText, route, status);
    }

    // ---------- Стоп-слова ----------

    private ImportItemStatus detectStatus(String nameText) {
        List<String> words = cyrillicWords(nameText);
        if (words.isEmpty()) {
            return ImportItemStatus.PENDING;
        }
        String type = words.get(0);
        if (matchesStopWord(type)) {
            return ImportItemStatus.SKIPPED;
        }
        if (isPartWord(type)) {
            for (int i = 1; i < words.size(); i++) {
                if (matchesStopWord(words.get(i))) {
                    return ImportItemStatus.SKIPPED_PART;
                }
            }
        }
        return ImportItemStatus.PENDING;
    }

    private static boolean matchesStopWord(String word) {
        for (Pattern pattern : STOP_WORDS) {
            if (pattern.matcher(word).matches()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPartWord(String word) {
        if (PART_WORDS_EXACT.contains(word)) {
            return true;
        }
        for (String prefix : PART_WORD_PREFIXES) {
            if (word.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** Кириллические слова в нижнем регистре, «ё» → «е». Дефис и точки разделяют слова. */
    private static List<String> cyrillicWords(String text) {
        List<String> words = new ArrayList<>();
        Matcher m = FIRST_CYRILLIC_WORD.matcher(text.toLowerCase(Locale.ROOT).replace('ё', 'е'));
        while (m.find()) {
            words.add(m.group());
        }
        return words;
    }

    private static Pattern stop(String regex) {
        return Pattern.compile(regex, Pattern.UNICODE_CASE);
    }

    // ---------- Маршрут ----------

    private Route detectRoute(String raw, String sku) {
        if (STURM_BRAND.matcher(raw).find()) {
            return Route.STURM;
        }
        if (STAVR_BRAND.matcher(raw).find()) {
            return Route.STAVR;
        }
        if (TEH_BRAND.matcher(raw).find()) {
            return Route.TEH;
        }
        if (KRATON_BRAND.matcher(raw).find()) {
            return Route.KRATON;
        }
        if (BRAIT_BRAND.matcher(raw).find()) {
            return Route.BRAIT;
        }
        if (BOHRER_BRAND.matcher(raw).find()) {
            return Route.BOHRER;
        }
        // Sub-бренды Sturm без слова «Sturm» в названии: артикулы HK… и NNNN-NN-…
        if (sku != null && STURM_SKU.matcher(sku).matches()) {
            return Route.STURM;
        }
        return Route.OTHER;
    }

    // ---------- Артикул и модель ----------

    private static boolean looksLikeSku(String token) {
        String t = trimPunctuation(token);
        if (t.length() < MIN_SKU_LENGTH) {
            return false;
        }
        if (t.chars().noneMatch(Character::isDigit)) {
            return false;
        }
        return !NUMBER_WITH_UNIT.matcher(t).matches();
    }

    private static List<String> extractModels(String nameText) {
        List<String> models = new ArrayList<>();
        Matcher m = MODEL.matcher(nameText);
        while (m.find() && models.size() < MAX_MODELS) {
            String model = trimPunctuation(m.group());
            // Слишком короткие («S2») и «число+единица» дают шум в поиске.
            if (model.length() >= MIN_SKU_LENGTH && !models.contains(model)) {
                models.add(model);
            }
        }
        return models;
    }

    private static String trimPunctuation(String s) {
        return s.replaceAll("^[,.;:\"'()\\[\\]]+|[,.;:\"'()\\[\\]/\\-]+$", "");
    }
}
