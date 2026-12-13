package ru.fisher.ToolsMarket.supplierimport.source;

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
 * teh-russia.ru: бренд TEH (в русских описаниях — «ТЕН»).
 * В выдаче поиска нет артикула и цены, поэтому карточки дочитываются со страниц товара.
 * Поиск идёт с {@code spell=0}: иначе сайт «исправляет» латинский артикул на кириллицу и ничего не находит.
 */
@Slf4j
@Component
public class TehSource implements SupplierSource {

    static final String BASE_URL = "https://teh-russia.ru";
    static final String SITE = "teh-russia.ru";
    static final int MAX_CANDIDATES = 5;

    private final PoliteHttpClient http;

    public TehSource(PoliteHttpClient http) {
        this.http = http;
    }

    @Override
    public Route route() {
        return Route.TEH;
    }

    @Override
    public String site() {
        return SITE;
    }

    @Override
    public List<SearchHit> search(String query) throws IOException {
        String url = BASE_URL + "/search/?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8) + "&spell=0";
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
                    log.warn("teh-russia.ru: не удалось разобрать {}: {}", hit.url(), e.getMessage());
                }
            } catch (IOException e) {
                log.warn("teh-russia.ru: не удалось разобрать {}: {}", hit.url(), e.getMessage());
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
        for (Element card : doc.select(".search-page-wrap .items .item")) {
            Element link = card.selectFirst("a.title[href]");
            if (link == null) {
                continue;
            }
            String title = link.text()
                    .replaceAll("\\s+", " ")
                    .replaceAll("\\s*;\\s*$", "")
                    .trim();
            hits.add(new SearchHit(null, title, cleanUrl(link.absUrl("href")), null));
        }
        return hits;
    }

    SupplierProduct parseProduct(Document doc, String url) {
        String productUrl = canonicalUrl(doc, url);
        Element h1 = doc.selectFirst("h1#pagetitle, h1");
        Element sku = doc.selectFirst(".product-info-headnote__article .article__value");
        Element description = doc.selectFirst("#desc .detail-text-wrap[itemprop=description], #desc .detail-text-wrap");

        return new SupplierProduct(
                SITE,
                productUrl,
                h1 == null ? null : h1.text().replaceAll("\\s+", " ").trim(),
                sku == null ? null : blankToNull(sku.text()),
                price(doc),
                breadcrumbs(doc),
                specs(doc),
                images(doc),
                description == null || description.text().isBlank() ? null : description.html());
    }

    private static BigDecimal price(Document doc) {
        Element meta = doc.selectFirst("meta[itemprop=price][content]");
        if (meta != null) {
            BigDecimal price = PriceParser.parse(meta.attr("content"));
            if (price != null) {
                return price;
            }
        }
        Element value = doc.selectFirst(".price[data-value]");
        if (value != null) {
            BigDecimal price = PriceParser.parse(value.attr("data-value"));
            if (price != null) {
                return price;
            }
        }
        Element visible = doc.selectFirst(".price_value");
        return visible == null ? null : PriceParser.parse(visible.text());
    }

    private static List<String> breadcrumbs(Document doc) {
        List<String> crumbs = new ArrayList<>();
        for (Element item : doc.select(".breadcrumbs a .breadcrumbs__item-name")) {
            String text = item.text().trim();
            if (!text.isEmpty() && !text.equalsIgnoreCase("Главная") && !text.equalsIgnoreCase("Каталог")
                    && !text.equalsIgnoreCase("Поиск") && !crumbs.contains(text)) {
                crumbs.add(text);
            }
        }
        return crumbs;
    }

    private static List<RawSpec> specs(Document doc) {
        List<RawSpec> specs = new ArrayList<>();
        for (Element row : doc.select("#props table.props_list tr[itemprop=additionalProperty]")) {
            Element name = row.selectFirst(".js-prop-title");
            Element value = row.selectFirst(".js-prop-value");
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

    private static List<String> images(Document doc) {
        Set<String> urls = new LinkedHashSet<>();
        for (Element link : doc.select("a.detail-gallery-big__link[href]")) {
            String href = link.absUrl("href");
            if (!href.isEmpty() && !href.startsWith("data:")) {
                urls.add(href);
            }
        }
        return new ArrayList<>(urls);
    }

    private static String canonicalUrl(Document doc, String fallback) {
        Element link = doc.selectFirst("link[rel=canonical][href]");
        String canonical = link == null ? null : link.absUrl("href");
        return cleanUrl(canonical == null || canonical.isBlank() ? fallback : canonical);
    }

    /** Убирает query и fragment: выдача добавляет {@code ?sphrase_id}, ручная ссылка может прийти с {@code #props}. */
    private static String cleanUrl(String url) {
        if (url == null) {
            return null;
        }
        int cut = url.length();
        int query = url.indexOf('?');
        if (query >= 0) {
            cut = query;
        }
        int fragment = url.indexOf('#');
        if (fragment >= 0 && fragment < cut) {
            cut = fragment;
        }
        return url.substring(0, cut);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
