package ru.fisher.ToolsMarket.supplierimport.source;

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
 * stavr-tools.ru (Bitrix). Выдача поиска содержит только ссылки с текстом вперемешку с категориями:
 * ни артикула, ни цены в ней нет. Поэтому {@link #search} открывает до {@value #MAX_CANDIDATES} первых ссылок
 * и оставляет те, где есть блок «Артикул» (у категорий его нет).
 */
@Component
public class StavrSource implements SupplierSource {

    static final String BASE_URL = "https://stavr-tools.ru";
    static final String SITE = "stavr-tools.ru";
    static final int MAX_CANDIDATES = 5;

    private final PoliteHttpClient http;

    public StavrSource(PoliteHttpClient http) {
        this.http = http;
    }

    @Override
    public Route route() {
        return Route.STAVR;
    }

    @Override
    public String site() {
        return SITE;
    }

    @Override
    public List<SearchHit> search(String query) throws IOException {
        String url = BASE_URL + "/search/?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        List<SearchHit> hits = new ArrayList<>();
        for (String candidate : parseSearchLinks(http.get(url))) {
            SupplierProduct product = parse(candidate);
            if (product.sku() != null) {
                hits.add(new SearchHit(product.sku(), product.name(), product.url(), product.price()));
            }
        }
        return hits;
    }

    @Override
    public SupplierProduct parse(String url) throws IOException {
        return parseProduct(http.get(url), url);
    }

    /** Ссылки каталога из выдачи без служебного {@code ?sphrase_id=}; порядок сохраняется, повторы убираются. */
    List<String> parseSearchLinks(Document doc) {
        Set<String> links = new LinkedHashSet<>();
        for (Element link : doc.select(".search-result .search-item h4 a[href]")) {
            String href = link.absUrl("href");
            int query = href.indexOf('?');
            if (query >= 0) {
                href = href.substring(0, query);
            }
            if (href.startsWith(BASE_URL + "/catalog/")) {
                links.add(href);
            }
            if (links.size() >= MAX_CANDIDATES) {
                break;
            }
        }
        return new ArrayList<>(links);
    }

    SupplierProduct parseProduct(Document doc, String url) {
        Element h1 = doc.selectFirst("h1");
        Element sku = doc.selectFirst(".article .value");
        Element price = doc.selectFirst(".prices_block .price_value_block .values_wrapper");
        Element description = doc.selectFirst(".detail_text");
        String skuText = sku == null ? "" : sku.text().trim();

        return new SupplierProduct(
                SITE,
                url,
                h1 == null ? null : h1.text().replaceAll("\\s+", " ").trim(),
                skuText.isEmpty() ? null : skuText,
                price == null ? null : PriceParser.parse(price.text()),
                parseBreadcrumbs(doc),
                parseSpecs(doc),
                parseImages(doc),
                description == null || description.text().isBlank() ? null : description.html());
    }

    /**
     * Берём только ссылки самих пунктов: у раздела есть выпадающий список соседних категорий,
     * он в путь не входит. «Главная», «Каталог продукции …» и название товара (без ссылки) пропускаем.
     */
    private List<String> parseBreadcrumbs(Document doc) {
        List<String> crumbs = new ArrayList<>();
        for (Element name : doc.select(".breadcrumbs .bx-breadcrumb-item > a[itemprop=item] > span[itemprop=name]")) {
            String text = name.text().trim();
            if (!text.isEmpty() && !text.equalsIgnoreCase("Главная") && !text.startsWith("Каталог")) {
                crumbs.add(text);
            }
        }
        return crumbs;
    }

    private List<RawSpec> parseSpecs(Document doc) {
        List<RawSpec> specs = new ArrayList<>();
        for (Element row : doc.select("table.props_list tr")) {
            Element name = row.selectFirst(".char_name");
            Element value = row.selectFirst(".char_value");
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

    /** Ссылка слайда ведёт на оригинал, {@code img} внутри — на уменьшенную копию из resize_cache. */
    private List<String> parseImages(Document doc) {
        Set<String> urls = new LinkedHashSet<>();
        for (Element link : doc.select(".item_slider .slides a.fancy[href]")) {
            String href = link.absUrl("href");
            if (!href.isEmpty()) {
                urls.add(href);
            }
        }
        return new ArrayList<>(urls);
    }
}
