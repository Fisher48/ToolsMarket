package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

/**
 * kraton.ru: описание и характеристики берём с сайта производителя. Цену — тоже с него (скрытый блок
 * «Рекомендованная розничная цена»), а если её нет, со страницы 100del.ru по ссылке «Купить онлайн»:
 * там тот же товар бывает заметно дороже РРЦ производителя. В выдаче поиска цены нет.
 */
@Component
public class KratonSource implements SupplierSource {

    private static final Logger log = LoggerFactory.getLogger(KratonSource.class);

    static final String BASE_URL = "https://kraton.ru";
    static final String SITE = "kraton.ru";

    /** Строки таблицы, которые не являются характеристиками товара. */
    private static final Set<String> SKIPPED_SPECS = Set.of("артикул", "базовая единица");

    private final PoliteHttpClient http;
    private final Del100PriceSource priceSource;

    public KratonSource(PoliteHttpClient http, Del100PriceSource priceSource) {
        this.http = http;
        this.priceSource = priceSource;
    }

    @Override
    public Route route() {
        return Route.KRATON;
    }

    @Override
    public String site() {
        return SITE;
    }

    @Override
    public List<SearchHit> search(String query) throws IOException {
        String url = BASE_URL + "/search/?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        return parseSearch(http.get(url));
    }

    @Override
    public SupplierProduct parse(String url) throws IOException {
        Document doc = http.get(url);
        SupplierProduct product = parseProduct(doc, url);
        BigDecimal official = parseOfficialPrice(doc);
        if (official != null) {
            return product.withPriceDetails(official, official, SITE, url);
        }
        String buyUrl = parseBuyOnlineUrl(doc);
        BigDecimal fallback = lookupPrice(buyUrl, url);
        return fallback == null ? product
                : product.withPriceDetails(fallback, null, Del100PriceSource.HOST, buyUrl);
    }

    /**
     * «Рекомендованная розничная цена» со страницы производителя. Блок скрыт в разметке ({@code d-none}),
     * но цена в нём есть; она предпочтительнее цены 100del.
     */
    BigDecimal parseOfficialPrice(Document doc) {
        Element block = doc.selectFirst(".content-price-block");
        if (block == null) {
            return null;
        }
        Element price = block.selectFirst(".catalog-element-detail__price");
        return price == null ? null : PriceParser.parse(price.text());
    }

    /** Сбой 100del не должен ронять позицию: без цены она уйдёт на ручной ввод. */
    private BigDecimal lookupPrice(String buyUrl, String url) {
        if (buyUrl == null) {
            return null;
        }
        try {
            return priceSource.priceByUrl(buyUrl).orElse(null);
        } catch (IOException e) {
            log.warn("Не удалось получить цену на 100del для {}: {}", url, e.getMessage());
            return null;
        }
    }

    List<SearchHit> parseSearch(Document doc) {
        List<SearchHit> hits = new ArrayList<>();
        for (Element card : doc.select(".catalog-item")) {
            Element link = card.selectFirst(".catalog-item-title a");
            if (link == null) {
                continue;
            }
            String sku = skuText(card.selectFirst(".catalog-item-sku-number"));
            String title = link.hasAttr("title") ? link.attr("title") : link.text();
            hits.add(new SearchHit(sku, title.trim(), link.absUrl("href"), null));
        }
        return hits;
    }

    SupplierProduct parseProduct(Document doc, String url) {
        Element h1 = doc.selectFirst("h1.catalog-element-detail__title");
        Element purpose = doc.selectFirst(".catalog-element-detail__tab-purpose-box");
        return new SupplierProduct(
                SITE,
                url,
                h1 == null ? null : h1.text().trim(),
                skuText(doc.selectFirst(".catalog-element-detail__sku-number")),
                null,
                parseBreadcrumbs(doc),
                parseSpecs(doc),
                parseImages(doc),
                purpose == null || purpose.text().isBlank() ? null : purpose.html());
    }

    /** Ссылка «Купить онлайн» на страницу товара в 100del.ru. */
    String parseBuyOnlineUrl(Document doc) {
        Element link = doc.selectFirst("a.js-b2b-buyonline[href]");
        return link == null ? null : link.absUrl("href");
    }

    private static String skuText(Element element) {
        if (element == null) {
            return null;
        }
        String sku = element.text().replaceFirst("^Арт\\.?\\s*", "").trim();
        return sku.isEmpty() ? null : sku;
    }

    /** «Главная», «Каталог» и последний пункт (название товара, без ссылки) в путь категории не входят. */
    private List<String> parseBreadcrumbs(Document doc) {
        List<String> crumbs = new ArrayList<>();
        for (Element item : doc.select("ul.breadcrumb li.breadcrumb-item")) {
            if (item.selectFirst("a") == null) {
                continue;
            }
            Element name = item.selectFirst("[itemprop=name]");
            String text = (name == null ? item.text() : name.text()).trim();
            if (!text.isEmpty() && !text.equalsIgnoreCase("Каталог") && !text.equalsIgnoreCase("Главная")) {
                crumbs.add(text);
            }
        }
        return crumbs;
    }

    private List<RawSpec> parseSpecs(Document doc) {
        List<RawSpec> specs = new ArrayList<>();
        for (Element item : doc.select(".catalog-element-detail__tab-properties-item")) {
            Element name = item.selectFirst(".catalog-element-detail__tab-properties-item-name-content");
            Element value = item.selectFirst(".catalog-element-detail__tab-properties-item-value-content");
            if (name == null || value == null) {
                continue;
            }
            String key = name.text().trim();
            String val = value.text().trim();
            if (!key.isEmpty() && !val.isEmpty() && !SKIPPED_SPECS.contains(key.toLowerCase())) {
                specs.add(new RawSpec(key, val));
            }
        }
        return specs;
    }

    /** Ссылка галереи ведёт на большой файл, а {@code img} внутри — на уменьшенную копию. */
    private List<String> parseImages(Document doc) {
        Set<String> urls = new LinkedHashSet<>();
        for (Element link : doc.select(".catalog-element-detail__images-view a[data-fancybox][href]")) {
            String href = link.absUrl("href");
            if (!href.isEmpty()) {
                urls.add(href);
            }
        }
        return new ArrayList<>(urls);
    }
}
