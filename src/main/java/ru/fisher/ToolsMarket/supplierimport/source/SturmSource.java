package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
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
 * sturmtools.ru: бренды Sturm, Hanskonner, Энергомаш и СОЮЗ.
 * Разбор страниц вынесен в package-private методы, которые принимают готовый Document,
 * чтобы тесты работали на сохранённых образцах без сети.
 */
@Component
public class SturmSource implements SupplierSource {

    static final String BASE_URL = "https://sturmtools.ru";
    static final String SITE = "sturmtools.ru";

    private final PoliteHttpClient http;

    public SturmSource(PoliteHttpClient http) {
        this.http = http;
    }

    @Override
    public Route route() {
        return Route.STURM;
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
        for (Element card : doc.select(".catalog-card")) {
            Element titleLink = card.selectFirst("a.catalog-card__title");
            if (titleLink == null) {
                continue;
            }
            Element code = card.selectFirst(".catalog-card__code");
            String sku = code == null ? null : code.text().replaceFirst("^Арт\\.?\\s*", "").trim();
            String title = titleLink.hasAttr("title") ? titleLink.attr("title") : titleLink.text();
            Element price = card.selectFirst(".catalog-card__price");
            hits.add(new SearchHit(
                    sku == null || sku.isEmpty() ? null : sku,
                    title.trim(),
                    titleLink.absUrl("href"),
                    price == null ? null : PriceParser.parse(price.text())));
        }
        return hits;
    }

    SupplierProduct parseProduct(Document doc, String url) {
        Element h1 = doc.selectFirst("h1");
        Element sku = doc.selectFirst("div.font-size-14:contains(Артикул) b");
        Element price = doc.selectFirst(".catalog-pay__price");
        Element description = doc.selectFirst("#description .collapse-panel__wrapper");

        return new SupplierProduct(
                SITE,
                url,
                h1 == null ? null : h1.text().trim(),
                sku == null ? null : sku.text().trim(),
                price == null ? null : PriceParser.parse(price.text()),
                parseBreadcrumbs(doc),
                parseSpecs(doc),
                parseImages(doc),
                description == null ? null : description.html());
    }

    /** «Каталог» и последний пункт (название товара, без ссылки) в путь категории не входят. */
    private List<String> parseBreadcrumbs(Document doc) {
        List<String> crumbs = new ArrayList<>();
        for (Element item : doc.select("ol.breadcrumb li")) {
            Element link = item.selectFirst("a");
            if (link == null) {
                continue;
            }
            String text = link.text().trim();
            if (!text.isEmpty() && !text.equalsIgnoreCase("Каталог") && !text.equalsIgnoreCase("Главная")) {
                crumbs.add(text);
            }
        }
        return crumbs;
    }

    private List<RawSpec> parseSpecs(Document doc) {
        Elements items = doc.select("#characteristic .specifications__item");
        if (items.isEmpty()) {
            items = doc.select(".specifications__item");
        }
        List<RawSpec> specs = new ArrayList<>();
        for (Element item : items) {
            Element name = item.selectFirst(".specifications__parameter");
            Element value = item.selectFirst(".specifications__value");
            if (name != null && value != null) {
                specs.add(new RawSpec(name.text().trim(), value.text().trim()));
            }
        }
        return specs;
    }

    /** Большая галерея ({@code .lightgallery}): адрес лежит в data-src слайда; миниатюры дублируют те же файлы. */
    private List<String> parseImages(Document doc) {
        Set<String> urls = new LinkedHashSet<>();
        for (Element slide : doc.select(".catalog-slider__wrapper.lightgallery .catalog-slider__slide")) {
            String src = slide.attr("data-src");
            if (src.isEmpty()) {
                Element img = slide.selectFirst("img");
                src = img == null ? "" : img.attr("src");
            }
            if (src.isEmpty() || src.startsWith("data:")) {
                continue;
            }
            urls.add(src.startsWith("http") ? src : BASE_URL + src);
        }
        return new ArrayList<>(urls);
    }
}
