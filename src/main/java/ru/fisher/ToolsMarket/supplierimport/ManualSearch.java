package ru.fisher.ToolsMarket.supplierimport;

import ru.fisher.ToolsMarket.supplierimport.model.ImportItem;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Ссылки для ручной проверки цены. Автоматически эти сайты не опрашиваются:
 * vseinstrumenti.ru закрыт капчей, а поисковики без ключа не отдают результаты.
 */
public final class ManualSearch {

    private static final int MAX_QUERY = 120;

    private ManualSearch() {
    }

    public static String vseinstrumenti(String query) {
        return "https://www.vseinstrumenti.ru/search/?what=" + encode(query);
    }

    public static String yandex(String query) {
        return "https://yandex.ru/search/?text=" + encode(query + " цена");
    }

    /** Запрос для поиска вручную: артикул плюс название, а если названия нет — исходная строка списка. */
    public static String queryFor(ImportItem item) {
        String base = item.getName() != null && !item.getName().isBlank() ? item.getName() : item.getRawText();
        String sku = item.getSku();
        String query = sku != null && !sku.isBlank() && !base.contains(sku) ? sku + " " + base : base;
        query = query.replaceAll("\\s+", " ").trim();
        return query.length() > MAX_QUERY ? query.substring(0, MAX_QUERY) : query;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
