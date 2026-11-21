package ru.fisher.ToolsMarket.supplierimport.source;

import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;
import java.util.List;

/**
 * Сайт поставщика: поиск карточек и разбор страницы товара.
 * Выбор однозначного совпадения вынесен в {@link HitMatcher}, чтобы источник не знал о правилах сопоставления.
 */
public interface SupplierSource {

    /** Маршрут, для которого этот сайт «свой». */
    Route route();

    /** Домен сайта, например {@code sturmtools.ru}; пишется в product.source_site. */
    String site();

    /** Поиск по артикулу или модели. Пустой список — на сайте ничего не найдено. */
    List<SearchHit> search(String query) throws IOException;

    SupplierProduct parse(String url) throws IOException;
}
