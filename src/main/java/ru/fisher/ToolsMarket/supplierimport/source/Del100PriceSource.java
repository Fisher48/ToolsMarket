package ru.fisher.ToolsMarket.supplierimport.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Map;
import java.util.Optional;

/**
 * Цена товара на 100del.ru. У kraton.ru своей публичной цены нет: кнопка «Купить онлайн» ведёт на 100del,
 * а там цену подгружает JS, поэтому берём её тем же AJAX-запросом, что и страница.
 */
@Component
public class Del100PriceSource {

    static final String HOST = "100del.ru";
    static final String META_URL = "https://100del.ru/local/ajax/catalog-card-meta.php";

    private final PoliteHttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    public Del100PriceSource(PoliteHttpClient http) {
        this.http = http;
    }

    /** Принимает только адреса 100del.ru: ссылка приходит со стороннего сайта, на другие хосты не ходим. */
    public Optional<BigDecimal> priceByUrl(String productUrl) throws IOException {
        if (!isDel100(productUrl)) {
            return Optional.empty();
        }
        Optional<String> id = parseProductId(http.get(productUrl));
        if (id.isEmpty()) {
            return Optional.empty();
        }
        String json = http.postForm(META_URL, Map.of("ids[]", id.get()), productUrl);
        return parsePrice(json, id.get());
    }

    static boolean isDel100(String url) {
        try {
            String host = url == null ? null : URI.create(url).getHost();
            return host != null && (host.equals(HOST) || host.endsWith("." + HOST));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Основной товар страницы помечен {@code data-catalog-meta-view="detail"}; остальные блоки — похожие товары. */
    Optional<String> parseProductId(Document doc) {
        Element box = doc.selectFirst(".js-card-price-box[data-catalog-meta-view=detail][data-product-id]");
        if (box == null || box.attr("data-product-id").isBlank()) {
            return Optional.empty();
        }
        return Optional.of(box.attr("data-product-id").trim());
    }

    /** Ноль и отсутствие цены означают «цены нет», а не бесплатный товар. */
    Optional<BigDecimal> parsePrice(String json, String id) throws IOException {
        JsonNode item = mapper.readTree(json).path("data").path("items").path(id);
        JsonNode current = item.path("currentPrice");
        if (!current.isNumber() || current.decimalValue().signum() <= 0) {
            return Optional.empty();
        }
        return Optional.of(current.decimalValue());
    }
}
