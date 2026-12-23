package ru.fisher.ToolsMarket.supplierimport.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.parser.Parser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Каталог hanskonner.ru из двух статических JS-файлов: catalog-data.js (Hanskonner: описание,
 * характеристики, галерея) и catalog-feed.js (все бренды: цена, категория, фото, включая Sturm! и
 * Энергомаш). Загружается один раз и используется и как источник карточек Hanskonner, и как индекс
 * «название → SKU» для строк без артикула.
 */
@Component
public class HanskonnerCatalog {

    public static final String SITE = "hanskonner.ru";
    public static final String BASE_URL = "https://hanskonner.ru";

    static final String CATALOG_URL = BASE_URL + "/assets/catalog-data.js";
    static final String FEED_URL = BASE_URL + "/assets/catalog-feed.js";
    static final int MAX_BODY_BYTES = 32 * 1024 * 1024;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record CatalogProduct(
            String sku,
            String brand,
            String name,
            List<String> nameAliases,
            BigDecimal price,
            List<String> breadcrumbs,
            List<RawSpec> specs,
            List<String> images,
            String description) {
    }

    private final PoliteHttpClient http;
    private volatile Map<String, CatalogProduct> bySku;

    @Autowired
    public HanskonnerCatalog(PoliteHttpClient http) {
        this.http = http;
    }

    /** Для тестов: без сети, из сохранённых кусков JS. */
    HanskonnerCatalog(String catalogJs, String feedJs) {
        this.http = null;
        try {
            this.bySku = parse(catalogJs, feedJs);
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public List<CatalogProduct> products() throws IOException {
        return List.copyOf(load().values());
    }

    public Optional<CatalogProduct> findBySku(String sku) throws IOException {
        String key = skuKey(sku);
        return key.isEmpty() ? Optional.empty() : Optional.ofNullable(load().get(key));
    }

    public static String skuKey(String sku) {
        if (sku == null) {
            return "";
        }
        return sku.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    public static String canonicalUrl(String sku) {
        String encoded = java.net.URLEncoder.encode(sku, java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        return BASE_URL + "/?product=" + encoded;
    }

    private Map<String, CatalogProduct> load() throws IOException {
        Map<String, CatalogProduct> loaded = bySku;
        if (loaded != null) {
            return loaded;
        }
        synchronized (this) {
            loaded = bySku;
            if (loaded == null) {
                if (http == null) {
                    throw new IOException("Каталог hanskonner.ru недоступен");
                }
                String catalogJs = http.getText(CATALOG_URL, MAX_BODY_BYTES);
                String feedJs = http.getText(FEED_URL, MAX_BODY_BYTES);
                loaded = parse(catalogJs, feedJs);
                bySku = loaded;
            }
            return loaded;
        }
    }

    private static Map<String, CatalogProduct> parse(String catalogJs, String feedJs) throws IOException {
        Map<String, MutableProduct> merged = new LinkedHashMap<>();
        JsonNode catalog = readArray(catalogJs, "catalog-data.js");
        for (JsonNode node : catalog) {
            String sku = text(node, "sku");
            if (sku.isEmpty()) {
                continue;
            }
            MutableProduct product = new MutableProduct(sku, "Hanskonner");
            product.name = text(node, "name");
            if (!product.name.isEmpty()) {
                product.names.add(product.name);
            }
            product.price = positivePrice(node, "retailPrice", "price");
            product.breadcrumbs = breadcrumbs(node.get("catalogPath"));
            product.specs = parseSpecs(node.get("specs"));
            product.images.addAll(images(node.get("gallery")));
            if (product.images.isEmpty()) {
                product.images.addAll(images(node.get("image")));
            }
            String description = text(node, "description");
            product.description = description.isEmpty() ? null : description;
            merged.put(skuKey(sku), product);
        }

        JsonNode feed = readArray(feedJs, "catalog-feed.js");
        for (JsonNode node : feed) {
            String sku = text(node, "sku");
            if (sku.isEmpty()) {
                continue;
            }
            String key = skuKey(sku);
            String brand = text(node, "brand");
            String feedName = text(node, "name");
            BigDecimal price = positivePrice(node, "retailPrice", "price");
            List<String> feedBreadcrumbs = breadcrumbs(node.get("catalogPath"));
            List<String> feedImages = images(node.get("feedPictures"));
            MutableProduct product = merged.get(key);
            if (product == null) {
                product = new MutableProduct(sku, brand.isEmpty() ? "Hanskonner" : brand);
                product.name = feedName;
                if (!feedName.isEmpty()) {
                    product.names.add(feedName);
                }
                product.price = price;
                product.breadcrumbs = feedBreadcrumbs;
                product.images.addAll(feedImages);
                merged.put(key, product);
                continue;
            }
            if (!brand.isEmpty()) {
                product.brand = brand;
            }
            if (!feedName.isEmpty()) {
                product.name = feedName;
                product.names.add(feedName);
            }
            if (price != null) {
                product.price = price;
            }
            if (!feedBreadcrumbs.isEmpty() && product.breadcrumbs.isEmpty()) {
                product.breadcrumbs = feedBreadcrumbs;
            }
            for (String image : feedImages) {
                if (!product.images.contains(image)) {
                    product.images.add(image);
                }
            }
        }

        Map<String, CatalogProduct> result = new LinkedHashMap<>();
        for (Map.Entry<String, MutableProduct> entry : merged.entrySet()) {
            result.put(entry.getKey(), entry.getValue().build());
        }
        return Collections.unmodifiableMap(result);
    }

    private static final class MutableProduct {
        final String sku;
        String brand;
        String name = "";
        final Set<String> names = new LinkedHashSet<>();
        BigDecimal price;
        List<String> breadcrumbs = List.of();
        List<RawSpec> specs = List.of();
        final List<String> images = new ArrayList<>();
        String description;

        MutableProduct(String sku, String brand) {
            this.sku = sku;
            this.brand = brand;
        }

        CatalogProduct build() {
            return new CatalogProduct(sku, brand, name, List.copyOf(names), price,
                    List.copyOf(breadcrumbs), List.copyOf(specs), List.copyOf(images), description);
        }
    }

    private static JsonNode readArray(String js, String name) throws IOException {
        if (js == null) {
            throw new IOException("Пустой файл " + name);
        }
        int start = js.indexOf('[');
        int end = js.lastIndexOf(']');
        if (start < 0 || end <= start) {
            throw new IOException("В " + name + " не найден JSON-массив");
        }
        return MAPPER.readTree(js.substring(start, end + 1));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText("").trim();
    }

    private static BigDecimal positivePrice(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                continue;
            }
            BigDecimal price;
            if (value.isNumber()) {
                price = value.decimalValue();
            } else {
                String text = value.asText("").trim();
                if (text.isEmpty()) {
                    continue;
                }
                try {
                    price = new BigDecimal(text.replace(',', '.'));
                } catch (NumberFormatException e) {
                    continue;
                }
            }
            if (price.signum() > 0) {
                return price;
            }
        }
        return null;
    }

    private static List<String> breadcrumbs(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (JsonNode item : node) {
            String value = item.asText("").trim();
            if (!value.isEmpty() && !value.equalsIgnoreCase("Без категории")
                    && !value.equalsIgnoreCase("Каталог") && !value.equalsIgnoreCase("Главная")) {
                result.add(value);
            }
        }
        return result;
    }

    private static List<RawSpec> parseSpecs(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<RawSpec> specs = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode item : node) {
            String line = Parser.unescapeEntities(item.asText(""), false).trim();
            int colon = line.indexOf(':');
            if (colon <= 0 || colon == line.length() - 1) {
                continue;
            }
            String name = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (name.isEmpty() || value.isEmpty() || !seen.add(name + "\u0000" + value)) {
                continue;
            }
            specs.add(new RawSpec(name, value));
        }
        return specs;
    }

    private static List<String> images(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                addImage(result, item.asText(""));
            }
        } else {
            addImage(result, node.asText(""));
        }
        return List.copyOf(result);
    }

    private static void addImage(Set<String> result, String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty()) {
            return;
        }
        if (url.startsWith("//")) {
            url = "https:" + url;
        } else if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = BASE_URL + (url.startsWith("/") ? "" : "/") + url;
        }
        result.add(url);
    }
}
