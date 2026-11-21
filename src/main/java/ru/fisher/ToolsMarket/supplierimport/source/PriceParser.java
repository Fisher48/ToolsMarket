package ru.fisher.ToolsMarket.supplierimport.source;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Достаёт цену из текста вида «640 р.», «24 469 ₽/шт», «1 790,50». */
public final class PriceParser {

    private static final Pattern PRICE = Pattern.compile("(\\d[\\d\\s\\u00A0]*)(?:[.,](\\d{1,2})(?!\\d))?");

    private PriceParser() {
    }

    /** @return цена или null, если числа нет или оно нулевое */
    public static BigDecimal parse(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = PRICE.matcher(text);
        if (!m.find()) {
            return null;
        }
        String integer = m.group(1).replaceAll("[\\s\\u00A0]", "");
        String fraction = m.group(2);
        BigDecimal price = new BigDecimal(fraction == null ? integer : integer + "." + fraction);
        return price.signum() > 0 ? price : null;
    }
}
