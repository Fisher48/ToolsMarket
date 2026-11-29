package ru.fisher.ToolsMarket.supplierimport.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * numberone.tools: поиск по {@code /search/?q=}, данные карточки — из JSON-LD Product,
 * а если его нет, из DOM-селекторов. Цена с сайта считается официальной для маршрута NUMBER_ONE.
 */
@Component
public class NumberOneSource implements SupplierSource {

    static final String BASE_URL = "https://numberone.tools";
    static final String SITE = "numberone.tools";
    /** В карточке артикул идёт с обозначением линейки: «CIW50/4.0-IN-2B №1». */
    private static final Pattern SERIES_SUFFIX = Pattern.compile("\\s*№\\s*\\d+\\s*$");

    private final PoliteHttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    public NumberOneSource(PoliteHttpClient http) {
        this.http = http;
    }

    @Override
    public Route route() {
        return Route.NUMBER_ONE;
    }

    @Override
    public String site() {
        return SITE;
    }

    @Override
    public List<SearchHit> search(String query) throws IOException {
        String cleaned = SERIES_SUFFIX.matcher(HitMatcher.coreName(query)).replaceFirst("").trim();
        if (cleaned.isBlank()) {
            cleaned = query;
        }
        String url = BASE_URL + "/search/?q=" + URLEncoder.encode(cleaned, StandardCharsets.UTF_8);
        return parseSearch(http.get(url));
    }

    @Override
    public SupplierProduct parse(String url) throws IOException {
        return parseProduct(http.get(url), url);
    }

    List<SearchHit> parseSearch(Document doc) {
        List<SearchHit> hits = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Element card : doc.select(".product-card")) {
            Element link = card.selectFirst("h3.product-card__title a[href], a.product-card__title[href], .product-card__title a[href]");
            if (link == null) {
                continue;
            }
            String href = link.absUrl("href");
            if (href.isBlank() || !seen.add(href)) {
                continue;
            }
            Element sku = card.selectFirst(".product-card__sku");
            Element price = card.selectFirst(".product-card__price");
            hits.add(new SearchHit(
                    normalizeSku(sku == null ? null : sku.text().replaceFirst("(?i)^арт(?:икул)?\\.?\\s*[:№#-]?\\s*", "")),
                    link.text().trim(),
                    href,
                    price == null ? null : PriceParser.parse(price.text())));
        }
        return hits;
    }

    SupplierProduct parseProduct(Document doc, String url) {
        JsonNode json = findProduct(doc);
        Element h1 = doc.selectFirst("h1");
        Element skuElement = doc.selectFirst(".ph-qr__sku-value, .ph-product__sku");
        Element priceElement = doc.selectFirst(".ph-hero__price-value, .ph-product__price");
        Element description = doc.selectFirst("#description, .ph-description");

        String name = text(json, "name");
        if (name == null) {
            name = h1 == null ? null : h1.text().replaceAll("\\s+", " ").trim();
        }
        String sku = normalizeSku(text(json, "sku"));
        if (sku == null && skuElement != null) {
            sku = normalizeSku(skuElement.text().replaceFirst("(?i)^арт(?:икул)?\\.?\\s*[:№#-]?\\s*", ""));
        }
        BigDecimal price = price(json);
        if (price == null && priceElement != null) {
            price = PriceParser.parse(priceElement.text());
        }
        String html = text(json, "description");
        if (html == null && description != null && !description.text().isBlank()) {
            html = description.html();
        }
        return new SupplierProduct(
                SITE,
                url,
                blankToNull(name),
                blankToNull(sku),
                price,
                breadcrumbs(json, doc),
                specs(doc),
                images(json, doc),
                html);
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

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText().trim() : null;
    }

    private static BigDecimal price(JsonNode product) {
        if (product == null) {
            return null;
        }
        JsonNode offers = product.path("offers");
        if (offers.isArray() && offers.size() > 0) {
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
        if (product != null) {
            JsonNode category = product.path("category");
            if (category.isTextual()) {
                for (String part : category.asText().split("[>/]")) {
                    addCrumb(result, part);
                }
            } else if (category.isArray()) {
                for (JsonNode item : category) {
                    addCrumb(result, item.asText());
                }
            }
        }
        if (result.isEmpty()) {
            for (Element link : doc.select(".breadcrumb a, .ph-breadcrumbs a")) {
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

    private List<RawSpec> specs(Document doc) {
        List<RawSpec> specs = new ArrayList<>();
        for (Element row : doc.select(".ph-spec-row")) {
            Element name = row.selectFirst(".ph-spec-row__name, .ph-spec-row__title, dt");
            Element value = row.selectFirst(".ph-spec-row__value, dd");
            if (name == null || value == null) {
                List<Element> cells = row.children();
                if (cells.size() < 2) {
                    continue;
                }
                name = cells.get(0);
                value = cells.get(1);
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
        if (product != null) {
            addImage(urls, product.path("image"));
        }
        if (urls.isEmpty()) {
            Element og = doc.selectFirst("meta[property=og:image][content]");
            if (og != null) {
                urls.add(og.attr("content"));
            }
            for (Element link : doc.select(".ph-gallery img[src], a[data-fancybox][href]")) {
                String href = link.hasAttr("href") ? link.absUrl("href") : link.absUrl("src");
                if (!href.isEmpty()) {
                    urls.add(href);
                }
            }
        }
        return urls.stream().map(NumberOneSource::absolute).toList();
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

    static String normalizeSku(String value) {
        return value == null ? null : blankToNull(SERIES_SUFFIX.matcher(value.trim()).replaceFirst(""));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
