package ru.fisher.ToolsMarket.supplierimport.source;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.net.URI;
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

    /** Сайты для поиска: свой сайт маршрута, а для OTHER — все зарегистрированные. */
    public List<SupplierSource> searchSources(Route route) {
        return forRoute(route).map(List::of).orElse(sources);
    }

    private static String hostOf(String url) {
        try {
            return url == null ? null : URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
