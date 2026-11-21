package ru.fisher.ToolsMarket.supplierimport.source;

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

/**
 * b2b.bohrer.ru. Без входа сайт показывает только РРЦ (оптовые цены видны после логина, логин не используется).
 * Цену берём только из блока с {@code data-b2b-price-state="public"} и подписью «РРЦ»: если сайт начнёт
 * показывать что-то другое, лучше остаться без цены и уйти на ручной ввод, чем записать оптовую цену как розничную.
 */
@Component
public class BohrerSource implements SupplierSource {

    static final String BASE_URL = "https://b2b.bohrer.ru";
    static final String SITE = "b2b.bohrer.ru";

    private static final String PUBLIC_PRICE = ".b2b-price-compare[data-b2b-price-state=public]";

    private final PoliteHttpClient http;

    public BohrerSource(PoliteHttpClient http) {
        this.http = http;
    }

    @Override
    public Route route() {
        return Route.BOHRER;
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
        return parseProduct(http.get(url), url);
    }

    List<SearchHit> parseSearch(Document doc) {
        List<SearchHit> hits = new ArrayList<>();
        for (Element card : doc.select("article.b2b-search-product")) {
            Element link = card.selectFirst(".b2b-search-product__content h3 a[href]");
            if (link == null) {
                continue;
            }
            Element sku = card.selectFirst(".b2b-search-product__content p:contains(Артикул) strong");
            hits.add(new SearchHit(
                    blankToNull(sku == null ? null : sku.text()),
                    link.text().trim(),
                    link.absUrl("href"),
                    retailPrice(card)));
        }
        return hits;
    }

    SupplierProduct parseProduct(Document doc, String url) {
        Element h1 = doc.selectFirst("h1");
        Element sku = doc.selectFirst(".info_item__article strong");
        Element description = doc.selectFirst(".detail_text");
        return new SupplierProduct(
                SITE,
                url,
                h1 == null ? null : h1.text().trim(),
                blankToNull(sku == null ? null : sku.text()),
                retailPrice(doc),
                parseBreadcrumbs(doc),
                parseSpecs(doc),
                parseImages(doc),
                description == null || description.text().isBlank() ? null : description.html());
    }

    /** РРЦ из публичного блока цены; null, если блока нет или подпись не «РРЦ». */
    private static BigDecimal retailPrice(Element scope) {
        Element box = scope.selectFirst(PUBLIC_PRICE);
        if (box == null) {
            return null;
        }
        Element label = box.selectFirst(".b2b-price-compare__label");
        Element value = box.selectFirst(".b2b-price-compare__primary");
        if (label == null || value == null || !label.text().trim().equalsIgnoreCase("РРЦ")) {
            return null;
        }
        return PriceParser.parse(value.text());
    }

    /** «Каталог» и последний пункт (название товара, без ссылки) в путь категории не входят. */
    private List<String> parseBreadcrumbs(Document doc) {
        List<String> crumbs = new ArrayList<>();
        for (Element link : doc.select("nav.b2b-breadcrumbs li a")) {
            String text = link.text().trim();
            if (!text.isEmpty() && !text.equalsIgnoreCase("Каталог") && !text.equalsIgnoreCase("Главная")) {
                crumbs.add(text);
            }
        }
        return crumbs;
    }

    private List<RawSpec> parseSpecs(Document doc) {
        List<RawSpec> specs = new ArrayList<>();
        for (Element item : doc.select(".b2b-characteristics-v2__item")) {
            Element name = item.selectFirst("dt");
            Element value = item.selectFirst("dd");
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

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
