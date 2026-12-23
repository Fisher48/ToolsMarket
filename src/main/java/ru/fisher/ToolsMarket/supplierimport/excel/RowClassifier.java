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
    // Тип товара ищем среди первых HEAD_WORDS слов, пропуская определения («Монтажный уголок»,
    // «Угольные щетки», «СТАЛЬНОЙ ШАРИК», «ПРОМ Саморез»). Любое другое слово (в том числе предлог)
    // обрывает просмотр: «Насадка для саморезов» и «Набор для уборки… щетка» не пропускаем.
    private static final List<Pattern> STOP_WORDS = List.of(
            stop("саморез(?:ы|а|ов|ам|ами)?"),
            stop("уголок|уголка|уголки|уголков|уголком"),
            stop("стартер(?:ы|а|ов)?"),
            stop("шарик(?:и|а|ов)?"),
            stop("шуруп(?:ы|а|ов)?"),
            stop("щетк(?:а|и|е|у|ой|ами)"),
            stop("якорь|якоря|якорей"),
            stop("фильтр(?:ы|а|ов|ом|у|е|ами)?"),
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
            "кожух", "рукоятк", "шток", "поршен", "поршн", "клапан", "вкладыш", "муфт",
            "шкив", "ремень", "ремн", "трос", "фланец", "фланц", "храповик", "комплект");
    // Короткие слова, которые нельзя сравнивать по началу: «вал» ловил бы «валик», «болт» — «болторез»,
    // «гайк» — «гайковерт».
    private static final List<String> PART_WORDS_EXACT = List.of(
            "вал", "вала", "ось", "оси",
            "болт", "болты", "болта", "болтов",
            "гайка", "гайки", "гайку", "гаек");

    private static final int HEAD_WORDS = 3;
    // Окончания прилагательных: «монтажный», «угольные», «соединительная»…
    private static final Pattern ADJECTIVE = Pattern.compile(
            ".{2,}(?:ый|ий|ой|ая|яя|ое|ее|ые|ие|ую|юю)");

    // ---------- Маршрутизация ----------
    private static final Pattern HANSKONNER_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:hanskonner|хансконнер|hans)(?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern STURM_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:sturm|энергомаш|союз)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern HANSKONNER_SKU = Pattern.compile("^HK\\d.*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern STURM_SKU = Pattern.compile("^\\d{4}-\\d{2}-.+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern STAVR_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:stavr|ставр)(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // Бренд TEH отдельным словом, латиницей или кириллицей: «ВАРТЕХ» и «Сибртех» — другие бренды.
    private static final Pattern TEH_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:teh|тен)(?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern KRATON_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:kraton|кратон)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern BRAIT_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:brait|брайт)(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern BOHRER_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:bohrer|mostek|mos\\s*tek|ritter)(?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern NUMBER_ONE_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:onemoto|number\\s*one|№\\s*1|industrial)(?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // Бренды, которые ищем на hoztorgr.ru: у них нет отдельного сайта производителя.
    private static final Pattern HOZTORG_BRAND =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:forza|форза|силач|gramex|грамекс|полесад|damento|даменто|"
                            + "grassman|грассман|hoztorgr|хозторг|варяг|varyag)(?![\\p{L}\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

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
        return classify(row.rowNum(), row.text(), row.sourceSku(), row.sourceSkuIsModel());
    }

    public RowCandidate classify(int rowNum, String text) {
        return classify(rowNum, text, null, false);
    }

    /**
     * B из списка поставщика важнее первого токена A: уникальное значение — артикул,
     * повторяющееся — модель (у C30TBF на сайте разные артикулы по размерам).
     * У STAVR B всегда модель: артикул на сайте внутренний и числовой.
     */
    public RowCandidate classify(int rowNum, String text, String sourceSku, boolean sourceSkuIsModel) {
        String raw = text == null ? "" : text.trim();
        String sourceRaw = sourceSku == null || sourceSku.isBlank() ? null : sourceSku.trim();
        if (ExcelErrors.isError(sourceRaw)) {
            sourceRaw = null;
        }
        String source = BrandWords.strip(sourceRaw);
        String[] tokens = raw.isEmpty() ? new String[0] : raw.split("\\s+");

        String sku = null;
        int nameStart = 0;
        boolean sourceIsModel = sourceSkuIsModel;
        List<String> models = new ArrayList<>();
        if (source != null) {
            if (sourceIsModel) {
                models.add(source);
            } else {
                sku = source;
            }
            int sourceTokens = leadingTokens(tokens, source);
            if (sourceTokens > 0) {
                nameStart = sourceTokens;
            } else if (tokens.length > 0 && looksLikeSku(tokens[0])) {
                // В A остался прежний артикул, а B — более точное значение.
                nameStart = 1;
            }
        } else if (tokens.length > 0 && looksLikeSku(tokens[0])) {
            sku = trimPunctuation(tokens[0]);
            nameStart = 1;
        }
        // Служебный токен после артикула («1041-05-12 rus Насадка…») в название не берём.
        if (nameStart > 0 && nameStart < tokens.length && tokens[nameStart].equalsIgnoreCase("rus")) {
            nameStart++;
        }
        String nameText = String.join(" ", java.util.Arrays.copyOfRange(tokens, nameStart, tokens.length));

        Route route = detectRoute(raw, sku, sourceRaw);
        if (source != null && !sourceIsModel && route == Route.STAVR && !isNumeric(source)) {
            sourceIsModel = true;
            sku = null;
            if (!models.contains(source)) {
                models.add(source);
            }
        }
        if (source != null && sourceIsModel) {
            for (String model : extractModels(nameText)) {
                if (models.stream().noneMatch(m -> m.equalsIgnoreCase(model))) {
                    models.add(model);
                }
            }
        } else if (source == null && sku == null) {
            models.addAll(extractModels(nameText));
        }

        ImportItemStatus status = detectStatus(nameText);

        return new RowCandidate(rowNum, raw, sku, List.copyOf(models), nameText, route, status,
                source, sourceIsModel);
    }

    /** Сколько первых токенов A совпадает с B (B может быть из нескольких слов: «SID 750-13Q»). */
    private static int leadingTokens(String[] tokens, String source) {
        String[] sourceTokens = source.trim().split("\\s+");
        if (sourceTokens.length == 0 || sourceTokens.length > tokens.length) {
            return 0;
        }
        for (int i = 0; i < sourceTokens.length; i++) {
            String left = tokenKey(tokens[i]);
            String right = tokenKey(sourceTokens[i]);
            if (left.isEmpty() || !left.equals(right)) {
                return 0;
            }
        }
        return sourceTokens.length;
    }

    private static String tokenKey(String token) {
        return token == null ? "" : token.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    // ---------- Стоп-слова ----------

    private ImportItemStatus detectStatus(String nameText) {
        List<String> words = cyrillicWords(nameText);
        int limit = Math.min(words.size(), HEAD_WORDS);
        for (int i = 0; i < limit; i++) {
            String original = words.get(i);
            String word = normalizeWord(original);
            if (matchesStopWord(word)) {
                return ImportItemStatus.SKIPPED;
            }
            if (isPartWord(word)) {
                // Запчасть: стоп-слово дальше в названии («СОБАЧКА СТАРТЕРА», «Фланец редуктора»).
                for (int j = i + 1; j < words.size(); j++) {
                    if (matchesStopWord(normalizeWord(words.get(j)))) {
                        return ImportItemStatus.SKIPPED_PART;
                    }
                }
                return ImportItemStatus.PENDING;
            }
            if (!isModifier(original, word)) {
                return ImportItemStatus.PENDING;
            }
        }
        return ImportItemStatus.PENDING;
    }

    /** Определение перед типом товара: прилагательное или бренд капсом («ПРОМ Саморез»). */
    private static boolean isModifier(String original, String normalized) {
        if (ADJECTIVE.matcher(normalized).matches()) {
            return true;
        }
        return original.length() >= 3 && original.equals(original.toUpperCase(Locale.ROOT));
    }

    private static String normalizeWord(String word) {
        return word.toLowerCase(Locale.ROOT).replace('ё', 'е');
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

    /** Кириллические слова в исходном регистре. Дефис и точки разделяют слова. */
    private static List<String> cyrillicWords(String text) {
        List<String> words = new ArrayList<>();
        Matcher m = FIRST_CYRILLIC_WORD.matcher(text);
        while (m.find()) {
            words.add(m.group());
        }
        return words;
    }

    private static Pattern stop(String regex) {
        return Pattern.compile(regex, Pattern.UNICODE_CASE);
    }

    // ---------- Маршрут ----------

    private Route detectRoute(String raw, String sku, String source) {
        String brandText = source == null ? raw : raw + " " + source;
        if (HANSKONNER_BRAND.matcher(brandText).find()) {
            return Route.HANSKONNER;
        }
        if (STURM_BRAND.matcher(brandText).find()) {
            return Route.STURM;
        }
        if (STAVR_BRAND.matcher(brandText).find()) {
            return Route.STAVR;
        }
        if (TEH_BRAND.matcher(brandText).find()) {
            return Route.TEH;
        }
        if (KRATON_BRAND.matcher(brandText).find()) {
            return Route.KRATON;
        }
        if (BRAIT_BRAND.matcher(brandText).find()) {
            return Route.BRAIT;
        }
        if (BOHRER_BRAND.matcher(brandText).find()) {
            return Route.BOHRER;
        }
        if (NUMBER_ONE_BRAND.matcher(brandText).find()) {
            return Route.NUMBER_ONE;
        }
        if (HOZTORG_BRAND.matcher(brandText).find()) {
            return Route.HOZTORG;
        }
        // Sub-бренды Sturm без слова «Sturm» в названии: артикулы HK… (Hanskonner) и NNNN-NN-… (Sturm)
        if (sku != null && HANSKONNER_SKU.matcher(sku).matches()) {
            return Route.HANSKONNER;
        }
        if (sku != null && STURM_SKU.matcher(sku).matches()) {
            return Route.STURM;
        }
        return Route.OTHER;
    }

    // ---------- Артикул и модель ----------

    private static boolean isNumeric(String value) {
        return value != null && !value.isEmpty() && value.chars().allMatch(Character::isDigit);
    }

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
