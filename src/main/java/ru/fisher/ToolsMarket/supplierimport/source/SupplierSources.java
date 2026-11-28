package ru.fisher.ToolsMarket.supplierimport.source;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Реестр сайтов поставщиков. */
@Component
public class SupplierSources {

    private final List<SupplierSource> sources;

    public SupplierSources(List<SupplierSource> sources) {
        this.sources = sources.stream().sorted(Comparator.comparing(SupplierSource::route)).toList();
    }

    public Optional<SupplierSource> forRoute(Route route) {
        return sources.stream().filter(s -> s.route() == route).findFirst();
    }

    /** Домены поддерживаемых сайтов: подсказка в форме ручной ссылки и в сообщении об ошибке. */
    public List<String> siteNames() {
        return sources.stream().map(SupplierSource::site).toList();
    }

    /** Сайт, которому принадлежит адрес карточки (по домену). */
    public Optional<SupplierSource> forUrl(String url) {
        String host = hostOf(url);
        if (host == null) {
            return Optional.empty();
        }
        return sources.stream()
                .filter(s -> host.equals(s.site()) || host.endsWith("." + s.site()))
                .findFirst();
    }

    /** Порядок поиска: сначала «свой» сайт маршрута, затем остальные. */
    public List<SupplierSource> inSearchOrder(Route preferred) {
        List<SupplierSource> ordered = new ArrayList<>();
        forRoute(preferred).ifPresent(ordered::add);
        sources.stream().filter(s -> !ordered.contains(s)).forEach(ordered::add);
        return ordered;
    }

    private static String hostOf(String url) {
        try {
            return url == null ? null : URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
