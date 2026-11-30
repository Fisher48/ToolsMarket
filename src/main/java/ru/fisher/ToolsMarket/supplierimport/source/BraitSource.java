package ru.fisher.ToolsMarket.supplierimport.source;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.http.PoliteHttpClient;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * fdbrait.ru: данные карточки берём с сайта, но цену не показываем автоматически —
 * её вводит админ вручную (решение пользователя).
 */
@Slf4j
@Component
public class BraitSource implements SupplierSource {

    static final String BASE_URL = "https://fdbrait.ru";
    static final String SITE = "fdbrait.ru";
    private static final int MAX_CANDIDATES = 5;

    private final PoliteHttpClient http;

    public BraitSource(PoliteHttpClient http) {
        this.http = http;
    }

    @Override
    public Route route() {
        return Route.BRAIT;
    }

    @Override
    public String site() {
        return SITE;
    }

    @Override
    public List<SearchHit> search(String query) throws IOException {
        // fdbrait отвечает 301 на «+» в query, и Jsoup зацикливается на редиректе. С %20 — сразу 200.
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8).replace("+", "%20");
        String url = BASE_URL + "/index.php?route=product/search&search=" + encoded;
        Document page;
        try {
            page = http.get(url);
        } catch (IOException e) {
            if (PoliteHttpClient.isRedirectLoop(e)) {
                log.warn("fdbrait: слишком много редиректов при поиске «{}»", query);
                return List.of();
            }
            throw e;
        }
        List<SearchHit> raw = parseSearch(page);
        List<SearchHit> result = new ArrayList<>();
        int parsed = 0;
        for (SearchHit hit : raw) {
            if (hit.sku() != null) {
                result.add(hit);
            } else if (parsed < MAX_CANDIDATES) {
                parsed++;
                SupplierProduct product = parse(hit.url());
                if (product.sku() != null) {
                    result.add(new SearchHit(product.sku(), product.name(), product.url(), product.price()));
                }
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
        Set<String> seen = new LinkedHashSet<>();
        for (Element card : doc.select(".product-layout.product-grid .product-thumb, .product-thumb")) {
            Element link = card.selectFirst("div.image a[href], .fw700 a[href], h4 a[href], "
                    + ".caption h4 a[href], a.product-thumb__title[href]");
            if (link == null) {
                continue;
            }
            String href = link.absUrl("href");
            if (href.isBlank() || !seen.add(href)) {
                continue;
            }
            Element image = card.selectFirst("img[alt]");
            String title = image != null && !image.attr("alt").isBlank()
                    ? image.attr("alt").trim()
                    : link.hasAttr("title") && !link.attr("title").isBlank()
                    ? link.attr("title").trim()
                    : link.text().trim();
            Element price = card.selectFirst(".price-new, .price");
            String sku = parseSku(card);
            if (sku == null) {
                Element legacy = card.selectFirst(".product-thumb__sku, .sku");
                sku = legacy == null ? null : blankToNull(legacy.text());
            }
            hits.add(new SearchHit(
                    sku,
                    title,
                    href,
                    price == null ? null : PriceParser.parse(price.text())));
        }
        return hits;
    }

    SupplierProduct parseProduct(Document doc, String url) {
        Element h1 = doc.selectFirst("h1.h2, h1");
        Element description = doc.selectFirst("#tab-description");
        return new SupplierProduct(
                SITE,
                url,
                h1 == null ? null : h1.text().replaceAll("\\s+", " ").trim(),
                parseSku(doc),
                null,
                parseBreadcrumbs(doc),
                parseSpecs(doc),
                parseImages(doc),
                description == null || description.text().isBlank() ? null : description.html());
    }

    /** В карточке артикул обычно стоит парой: подпись fw500 и значение в соседнем fw/td. */
    private String parseSku(Element root) {
        Element label = root.selectFirst("span.fw500, td.fw500");
        if (label == null) {
            return null;
        }
        Element value = label.nextElementSibling();
        if (value != null) {
            return blankToNull(value.text());
        }
        String text = label.text().replaceFirst("(?i)^арт(?:икул)?\\.?\\s*[:№#-]?\\s*", "").trim();
        return blankToNull(text);
    }

    private List<String> parseBreadcrumbs(Document doc) {
        List<String> crumbs = new ArrayList<>();
        for (Element link : doc.select("ul.breadcrumb li a")) {
            String text = link.text().trim();
            if (!text.isEmpty() && !text.equalsIgnoreCase("Главная") && !text.equalsIgnoreCase("Каталог")) {
                crumbs.add(text);
            }
        }
        return crumbs;
    }

    private List<RawSpec> parseSpecs(Document doc) {
        List<RawSpec> specs = new ArrayList<>();
        for (Element row : doc.select("#tab-specification table tr")) {
            List<Element> cells = row.select("td");
            if (cells.size() >= 2) {
                String name = cells.get(0).text().trim();
                String value = cells.get(1).text().trim();
                if (!name.isEmpty() && !value.isEmpty()) {
                    specs.add(new RawSpec(name, value));
                }
            }
        }
        return specs;
    }

    /** Миниатюры ведут на уменьшенные копии; большие ссылки лежат в a.thumbnail/a[href]. */
    private List<String> parseImages(Document doc) {
        Set<String> urls = new LinkedHashSet<>();
        for (Element link : doc.select("ul.thumbnails a.thumbnail[href], .slick_dop_img a[href]")) {
            String href = link.absUrl("href");
            if (!href.isEmpty() && !href.contains("-180x180")) {
                urls.add(href);
            }
        }
        return new ArrayList<>(urls);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
