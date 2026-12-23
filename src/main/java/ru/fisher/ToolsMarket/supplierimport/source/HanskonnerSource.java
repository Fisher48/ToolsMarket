package ru.fisher.ToolsMarket.supplierimport.source;

import org.jsoup.parser.Parser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * hanskonner.ru: карточки Hanskonner из локального объединённого каталога (catalog-data + catalog-feed).
 * Страница сайта SPA, поэтому поиск и разбор идут по скачанному каталогу, без запроса на каждый товар.
 */
@Component
public class HanskonnerSource implements SupplierSource {

    private final HanskonnerCatalog catalog;

    @Autowired
    public HanskonnerSource(HanskonnerCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Route route() {
        return Route.HANSKONNER;
    }

    @Override
    public String site() {
        return HanskonnerCatalog.SITE;
    }

    @Override
    public List<SearchHit> search(String query) throws IOException {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Optional<HanskonnerCatalog.CatalogProduct> exactSku = catalog.findBySku(query);
        if (exactSku.isPresent()) {
            return List.of(hit(exactSku.get()));
        }
        String queryKey = String.join(" ", SupplierNameResolver.tokens(query, null));
        if (queryKey.length() < 12) {
            return List.of();
        }
        List<SearchHit> hits = new ArrayList<>();
        for (HanskonnerCatalog.CatalogProduct product : catalog.products()) {
            if (!"hanskonner".equals(SupplierNameResolver.normalizeBrand(product.brand()))) {
                continue;
            }
            for (String name : product.nameAliases()) {
                String titleKey = String.join(" ", SupplierNameResolver.tokens(name, product.sku()));
                if (titleKey.equals(queryKey)
                        || titleKey.startsWith(queryKey)
                        || (titleKey.length() >= 12 && queryKey.startsWith(titleKey))) {
                    SearchHit hit = hit(product);
                    if (!hits.contains(hit)) {
                        hits.add(hit);
                    }
                    break;
                }
            }
            if (hits.size() >= 20) {
                break;
            }
        }
        return hits;
    }

    @Override
    public SupplierProduct parse(String url) throws IOException {
        String sku = productSku(url);
        if (sku == null) {
            throw new SupplierHttpException(404, false, "В ссылке hanskonner.ru нет параметра ?product=<артикул>");
        }
        HanskonnerCatalog.CatalogProduct product = catalog.findBySku(sku)
                .orElseThrow(() -> new SupplierHttpException(404, false,
                        "Товар " + sku + " не найден в каталоге hanskonner.ru"));
        return toSupplierProduct(product);
    }

    private static SearchHit hit(HanskonnerCatalog.CatalogProduct product) {
        return new SearchHit(product.sku(), product.name(), HanskonnerCatalog.canonicalUrl(product.sku()),
                product.price());
    }

    private static SupplierProduct toSupplierProduct(HanskonnerCatalog.CatalogProduct product) {
        return new SupplierProduct(
                HanskonnerCatalog.SITE,
                HanskonnerCatalog.canonicalUrl(product.sku()),
                product.name(),
                product.sku(),
                product.price(),
                product.breadcrumbs(),
                product.specs(),
                product.images(),
                descriptionHtml(product.description()));
    }

    private static String productSku(String url) {
        try {
            URI uri = URI.create(url);
            String query = uri.getRawQuery();
            if (query == null || query.isBlank()) {
                return null;
            }
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                String name = eq < 0 ? pair : pair.substring(0, eq);
                if ("product".equals(name)) {
                    String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                    return value.isBlank() ? null : value.trim();
                }
            }
            return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String descriptionHtml(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = Parser.unescapeEntities(raw, false);
        String html = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("\n", "<br>");
        return "<p>" + html + "</p>";
    }
}
