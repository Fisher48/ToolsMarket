package ru.fisher.ToolsMarket.supplierimport.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * hoztorgr.ru: на сайте нет отдельного брендового каталога, поэтому через него ищем Forza, СИЛАЧ,
 * GRAMEX, ПОЛЕСАД, DAMENTO и GRASSMAN. В карточках выдачи артикула нет, его приходится брать
 * со страницы товара. Страница содержит JSON-LD Product, из него берём артикул, цену и характеристики.
 */
@Slf4j
@Component
public class HoztorgrSource implements SupplierSource {

    static final String BASE_URL = "https://hoztorgr.ru";
    static final String SITE = "hoztorgr.ru";
    static final int MAX_CANDIDATES = 5;

    private final PoliteHttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    public HoztorgrSource(PoliteHttpClient http) {
        this.http = http;
    }

    @Override
    public Route route() {
        return Route.HOZTORG;
    }

    @Override
    public String site() {
        return SITE;
    }

    @Override
    public List<SearchHit> search(String query) throws IOException {
        String url = BASE_URL + "/catalog/?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        List<SearchHit> raw = parseSearch(http.get(url));
        List<SearchHit> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int parsed = 0;
        for (SearchHit hit : raw) {
            if (!seen.add(hit.url())) {
                continue;
            }
            if (hit.sku() != null) {
                result.add(hit);
                continue;
            }
            if (parsed >= MAX_CANDIDATES) {
                continue;
            }
            parsed++;
            try {
                SupplierProduct product = parse(hit.url());
                if (product.sku() != null) {
                    result.add(new SearchHit(product.sku(), product.name(), product.url(), product.price()));
                }
            } catch (SupplierHttpException e) {
                if (e.blocked()) {
                    throw e;
                }
                if (e.status() != 404) {
                    log.warn("hoztorgr: не удалось разобрать {}: {}", hit.url(), e.getMessage());
                }
            } catch (IOException e) {
                log.warn("hoztorgr: не удалось разобрать {}: {}", hit.url(), e.getMessage());
            }
        }
        return result;
    }

    @Override
    public SupplierProduct parse(String url) throws IOException {
        return parseProduct(http.get(url), url);
    }

    List<SearchHit> parseSearch(Document doc) {
        List<SearchHit> hits = new ArrayList<>();
        for (Element card : doc.select(".catalog-block__item")) {
            Element link = card.selectFirst(".catalog-block__info-title a[href]");
            if (link == null) {
                continue;
            }
            hits.add(new SearchHit(
                    null,
                    link.text().trim(),
                    link.absUrl("href"),
                    price(card)));
        }
        return hits;
    }

    SupplierProduct parseProduct(Document doc, String url) {
        JsonNode json = findProduct(doc);
        Element h1 = doc.selectFirst("h1");
        Element description = doc.selectFirst("#desc .js-detail-description, .js-detail-description");

        String name = text(json, "name");
        if (name == null) {
            name = h1 == null ? null : h1.text().replaceAll("\\s+", " ").trim();
        }
        String sku = domSku(doc);
        if (sku == null) {
            sku = blankToNull(text(json, "sku"));
        }
        BigDecimal price = price(json);
        if (price == null) {
            Element priceElement = doc.selectFirst(".price__new-val");
            price = priceElement == null ? null : PriceParser.parse(priceElement.text());
        }
        return new SupplierProduct(
                SITE,
                url,
                blankToNull(name),
                sku,
                price,
                breadcrumbs(json, doc),
                specs(json, doc),
                images(json, doc),
                description == null || description.text().isBlank() ? null : description.html());
    }

    private String domSku(Document doc) {
        Element sku = doc.selectFirst(".article .js-replace-article");
        if (sku != null) {
            String value = blankToNull(sku.attr("data-value"));
            if (value != null) {
                return value;
            }
        }
        Element article = doc.selectFirst(".article");
        if (article == null) {
            return null;
        }
        String value = article.text().replaceFirst("(?i)^арт(?:икул)?\\.?\\s*[:№#-]?\\s*", "").trim();
        return blankToNull(value);
    }

    private static BigDecimal price(Element scope) {
        Element meta = scope.selectFirst("meta[itemprop=price][content]");
        if (meta != null) {
            BigDecimal price = PriceParser.parse(meta.attr("content"));
            if (price != null) {
                return price;
            }
        }
        Element value = scope.selectFirst(".price__new-val");
        return value == null ? null : PriceParser.parse(value.text());
    }

    private JsonNode findProduct(Document doc) {
        for (Element script : doc.select("script[type=application/ld+json]")) {
            try {
                JsonNode product = findProductNode(mapper.readTree(script.data()));
                if (product != null) {
                    return product;
                }
            } catch (IOException ignored) {
                // Битый JSON-LD не должен ломать разбор карточки.
            }
        }
        return null;
    }

    private JsonNode findProductNode(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                JsonNode product = findProductNode(child);
                if (product != null) {
                    return product;
                }
            }
            return null;
        }
        if (!node.isObject()) {
            return null;
        }
        if (isProduct(node.get("@type"))) {
            return node;
        }
        return findProductNode(node.get("@graph"));
    }

    private static boolean isProduct(JsonNode type) {
        if (type == null) {
            return false;
        }
        if (type.isTextual()) {
            return "Product".equalsIgnoreCase(type.asText());
        }
        if (type.isArray()) {
            for (JsonNode item : type) {
                if (isProduct(item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BigDecimal price(JsonNode product) {
        if (product == null) {
            return null;
        }
        JsonNode offers = product.path("offers");
        if (offers.isArray() && !offers.isEmpty()) {
            offers = offers.get(0);
        }
        JsonNode price = offers.path("price");
        if (price.isNumber() && price.decimalValue().signum() > 0) {
            return price.decimalValue();
        }
        if (price.isTextual()) {
            return PriceParser.parse(price.asText());
        }
        return null;
    }

    private List<String> breadcrumbs(JsonNode product, Document doc) {
        List<String> result = new ArrayList<>();
        JsonNode category = product == null ? null : product.path("category");
        if (category != null && category.isTextual()) {
            for (String part : category.asText().split("[>/]")) {
                addCrumb(result, part);
            }
        } else if (category != null && category.isArray()) {
            for (JsonNode item : category) {
                addCrumb(result, item.asText());
            }
        }
        if (result.isEmpty()) {
            for (Element link : doc.select(".breadcrumbs a, ul.breadcrumbs a")) {
                addCrumb(result, link.text());
            }
        }
        return result;
    }

    private static void addCrumb(List<String> crumbs, String value) {
        String text = value == null ? "" : value.trim();
        if (!text.isEmpty() && !text.equalsIgnoreCase("Главная") && !text.equalsIgnoreCase("Каталог")
                && !crumbs.contains(text)) {
            crumbs.add(text);
        }
    }

    private List<RawSpec> specs(JsonNode product, Document doc) {
        List<RawSpec> specs = new ArrayList<>();
        JsonNode properties = product == null ? null : product.path("additionalProperty");
        if (properties != null && properties.isArray()) {
            for (JsonNode property : properties) {
                String name = text(property, "name");
                String value = text(property, "value");
                if (name != null && value != null) {
                    specs.add(new RawSpec(name, value));
                }
            }
        }
        if (!specs.isEmpty()) {
            return specs;
        }
        for (Element item : doc.select("#char .properties-group__item")) {
            Element name = item.selectFirst("[itemprop=name]");
            Element value = item.selectFirst("[itemprop=value]");
            if (name == null || value == null) {
                continue;
            }
            String key = name.text().trim();
            String val = value.text().trim();
            if (!key.isEmpty() && !val.isEmpty()) {
                specs.add(new RawSpec(key, val));
            }
        }
        return specs;
    }

    private List<String> images(JsonNode product, Document doc) {
        Set<String> urls = new LinkedHashSet<>();
        for (Element link : doc.select("a[data-fancybox=gallery][href]")) {
            String href = link.absUrl("href");
            if (!href.isEmpty()) {
                urls.add(href);
            }
        }
        addImage(urls, product == null ? null : product.path("image"));
        return urls.stream().map(HoztorgrSource::absolute).toList();
    }

    private static void addImage(Set<String> urls, JsonNode image) {
        if (image == null || image.isMissingNode() || image.isNull()) {
            return;
        }
        if (image.isTextual()) {
            String url = image.asText();
            if (!url.isBlank()) {
                urls.add(url);
            }
        } else if (image.isArray()) {
            for (JsonNode item : image) {
                addImage(urls, item);
            }
        } else if (image.isObject() && image.path("url").isTextual()) {
            addImage(urls, image.path("url"));
        }
    }

    private static String absolute(String url) {
        if (url == null || url.isBlank()) {
            return url;
        }
        if (url.startsWith("//")) {
            return "https:" + url;
        }
        return url.startsWith("http") ? url : BASE_URL + (url.startsWith("/") ? url : "/" + url);
    }

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText().trim() : null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
