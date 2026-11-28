package ru.fisher.ToolsMarket.supplierimport;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.attribute.NormalizedSpecs;
import ru.fisher.ToolsMarket.supplierimport.attribute.SpecNormalizer;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryResolution;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryResolver;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTree;
import ru.fisher.ToolsMarket.supplierimport.excel.RowCandidate;
import ru.fisher.ToolsMarket.supplierimport.excel.RowClassifier;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.price.PricePolicy;
import ru.fisher.ToolsMarket.supplierimport.source.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Обрабатывает одну позицию списка: ищет товар у нас, находит карточку на сайте поставщика,
 * определяет цену, категорию и характеристики. Результат пишется только в поля {@link ImportItem};
 * каталог не меняется (это делает {@link ItemApplier} после согласования).
 * <p>
 * Не сохраняет позицию и не глотает блокировку сайта: {@link SupplierHttpException#blocked()} уходит наверх,
 * чтобы раннер приостановил задание.
 */
@Slf4j
@Component
public class ItemProcessor {

    private static final int MAX_NAME = 512;
    private static final int MAX_SKU = 100;
    private static final int MAX_MODEL_QUERIES = 2;

    private final RowClassifier classifier;
    private final SupplierSources sources;
    private final ProductLookup lookup;
    private final PricePolicy pricePolicy;
    private final SpecNormalizer specNormalizer;
    private final CategoryResolver categoryResolver;
    private final int maxImages;

    public ItemProcessor(RowClassifier classifier,
                         SupplierSources sources,
                         ProductLookup lookup,
                         PricePolicy pricePolicy,
                         SpecNormalizer specNormalizer,
                         CategoryResolver categoryResolver,
                         @Value("${app.supplier-import.max-images:10}") int maxImages) {
        this.classifier = classifier;
        this.sources = sources;
        this.lookup = lookup;
        this.pricePolicy = pricePolicy;
        this.specNormalizer = specNormalizer;
        this.categoryResolver = categoryResolver;
        this.maxImages = maxImages;
    }

    /** Найденная карточка и все подходящие результаты поиска (больше одного — совпадение неоднозначно). */
    private record Located(SupplierSource source, SupplierProduct product, List<SearchHit> hits) {
        boolean ambiguous() {
            return hits.size() > 1;
        }
    }

    public void process(ImportItem item, CategoryTree tree) throws IOException {
        reset(item);
        RowCandidate row = classifier.classify(item.getRowNum(), item.getRawText());
        item.setRoute(row.route());

        // Без артикула и модели (BOHRER, часть KRATON) остаётся искать по названию на «своём» сайте.
        boolean byName = row.skuCandidate() == null && row.modelCandidates().isEmpty();
        List<String> queries = byName ? nameQueries(row) : queries(row);
        ProductLookup.Existing existing = findExisting(item, row).orElse(null);
        // Строку без артикула и модели иногда можно узнать только по тексту из прошлого импорта:
        // сохранённая ссылка позволяет разобрать карточку даже когда искать по названию нечем.
        if (queries.isEmpty() && (existing == null || existing.sourceUrl() == null)) {
            notFound(item, row, existing, existing == null
                    ? "В строке нет артикула и модели, искать нечем"
                    : "Товар есть в базе, но карточка на сайтах поставщиков не найдена: цену нужно ввести вручную");
            return;
        }
        Located located = locate(row, existing, queries, byName);
        // Модель, вытащенная из названия, часто не модель («Cr-V 150» → «V 150», «d14-30» — это размер):
        // если по ней ничего не нашлось, у позиции без артикула остаётся запасной заход по названию.
        if (located == null && !byName && row.skuCandidate() == null) {
            List<String> nameQueries = nameQueries(row);
            if (!nameQueries.isEmpty()) {
                located = search(row, nameQueries, true);
                byName = true;
            }
        }
        if (located == null) {
            notFound(item, row, existing, existing == null
                    ? "Товар не найден на сайтах поставщиков"
                    : "Товар есть в базе, но карточка на сайтах поставщиков не найдена: цену нужно ввести вручную");
            return;
        }
        String matchNote = row.skuCandidate() != null ? null
                : byName ? "Сопоставлено по названию, а не по артикулу" : "Сопоставлено по модели, а не по артикулу";
        fill(item, tree, row, existing, located, located.ambiguous() || row.skuCandidate() == null, matchNote);
    }

    /**
     * Разбирает карточку по ссылке, которую админ нашёл вручную. Сопоставление не проверяется — он выбрал сам,
     * поэтому из карточки берутся цена, категория и характеристики, а решение всегда требует согласования.
     */
    public void processFromUrl(ImportItem item, CategoryTree tree, String url) throws IOException {
        SupplierSource source = sources.forUrl(url).orElseThrow(() -> new ImportValidationException(
                "Ссылка должна быть с сайта поставщика: " + String.join(", ", sources.siteNames())));
        SupplierProduct product = source.parse(url);
        reset(item);
        RowCandidate row = classifier.classify(item.getRowNum(), item.getRawText());
        item.setRoute(row.route());
        Located located = new Located(source, product, List.of());
        ProductLookup.Existing existing = findExisting(item, row).orElse(null);
        fill(item, tree, row, existing, located, true, "Карточка указана вручную");
        // Ручная привязка не должна применяться сама, даже если цена не изменилась.
        if (item.getDecision() == ImportDecision.UNCHANGED) {
            item.setDecision(ImportDecision.NEEDS_APPROVAL);
        }
    }

    /** Заполняет позицию по найденной карточке. */
    private void fill(ImportItem item, CategoryTree tree, RowCandidate row, ProductLookup.Existing existing,
                      Located located, boolean forceApproval, String matchNote) {
        SupplierProduct product = located.product();
        if (existing == null) {
            existing = lookup.bySku(product.sku()).or(() -> lookup.bySourceUrl(product.url())).orElse(null);
        }

        boolean official = located.source().route() == row.route();
        List<String> notes = new ArrayList<>();
        if (located.ambiguous()) {
            notes.add("Найдено несколько карточек: " + String.join(", ", located.hits().stream().map(SearchHit::url).toList())
                    + ". Взята первая");
        }
        if (matchNote != null) {
            notes.add(matchNote);
        }
        if (!official) {
            notes.add("Цена с неофициального сайта " + located.source().site());
        }

        item.setStatus(ImportItemStatus.FOUND);
        item.setSourceUrl(truncate(product.url(), 1024));
        item.setSourceSite(product.site());
        item.setBreadcrumbs(product.breadcrumbs());
        List<String> images = product.imageUrls() == null ? List.of()
                : product.imageUrls().stream().limit(maxImages).toList();
        item.setImageUrls(images);

        NormalizedSpecs specs = specNormalizer.normalize(product.specs());
        item.setSpecs(specs.specs());
        item.setDescription(buildDescription(product.description(), specs.extraDescription(), product.url()));

        BigDecimal found = product.price();
        item.setOfficialPrice(official ? found : null);
        item.setProposedPrice(found);
        item.setFinalPrice(found);
        if (found != null) {
            item.setPriceEvidence(List.of(new PriceOffer(product.site(), product.url(), found)));
        } else {
            notes.add("Сайт не показывает цену");
        }

        ImportDecision decision;
        if (existing != null) {
            item.setProductId(existing.id());
            item.setSku(truncate(existing.sku(), MAX_SKU));
            item.setName(truncate(existing.name(), MAX_NAME));
            item.setCurrentPrice(existing.price());
            decision = pricePolicy.decideForExisting(existing.price(), found, official);
            if (forceApproval && decision == ImportDecision.AUTO_UPDATE) {
                decision = ImportDecision.NEEDS_APPROVAL;
            }
            if (located.ambiguous() && decision == ImportDecision.UNCHANGED) {
                decision = ImportDecision.NEEDS_APPROVAL;
            }
        } else {
            item.setSku(truncate(firstNonBlank(product.sku(), row.skuCandidate(), firstOrNull(row.modelCandidates())), MAX_SKU));
            item.setName(truncate(product.name(), MAX_NAME));
            decision = pricePolicy.decideForNew(found, official);
            if (forceApproval && decision == ImportDecision.NEW) {
                decision = ImportDecision.NEW_NEEDS_APPROVAL;
            }
            CategoryResolution resolution = categoryResolver.resolve(product.breadcrumbs(), tree);
            if (resolution.isExisting()) {
                item.setCategoryId(resolution.categoryId());
            } else if (resolution.isProposal()) {
                item.setCategoryProposal(resolution.proposal());
            } else {
                notes.add(resolution.otherNote());
            }
        }
        item.setDecision(decision);
        item.setMessage(notes.isEmpty() ? null : String.join("; ", notes));
    }

    // ---------- Поиск ----------

    /** Запросы к сайтам: артикул, а без него до двух моделей. */
    private List<String> queries(RowCandidate row) {
        if (row.skuCandidate() != null) {
            return List.of(row.skuCandidate());
        }
        return row.modelCandidates().stream().limit(MAX_MODEL_QUERIES).toList();
    }

    /** Запрос по названию: без упаковки и только если название достаточно длинное и у маршрута есть «свой» сайт. */
    private List<String> nameQueries(RowCandidate row) {
        if (sources.forRoute(row.route()).isEmpty() || !HitMatcher.isUsableName(row.nameText())) {
            return List.of();
        }
        String name = HitMatcher.stripPackaging(row.nameText());
        return List.of(row.route() == Route.KRATON ? HitMatcher.withDiameterSign(name) : name);
    }

    /**
     * Товар этой строки: сначала по артикулу или модели, а если так не нашлось — по точному тексту строки
     * из прошлого импорта. У строк без артикула это единственный способ узнать товар и его сохранённую ссылку на карточку.
     */
    private Optional<ProductLookup.Existing> findExisting(ImportItem item, RowCandidate row) {
        return findExisting(row).or(() -> lookup.byRowText(item.getRawText()));
    }

    private Optional<ProductLookup.Existing> findExisting(RowCandidate row) {
        if (row.skuCandidate() != null) {
            return lookup.bySku(row.skuCandidate());
        }
        for (String model : row.modelCandidates()) {
            Optional<ProductLookup.Existing> found = lookup.bySku(model);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private Located locate(RowCandidate row, ProductLookup.Existing existing, List<String> queries, boolean byName)
            throws IOException {
        // Повторный импорт: ссылка на карточку уже известна, поиск не нужен.
        if (existing != null && existing.sourceUrl() != null) {
            Optional<SupplierSource> known = sources.forUrl(existing.sourceUrl());
            if (known.isPresent()) {
                try {
                    return new Located(known.get(), known.get().parse(existing.sourceUrl()), List.of());
                } catch (SupplierHttpException e) {
                    if (e.blocked()) {
                        throw e;
                    }
                    if (e.status() == 404) {
                        // Ссылка протухла: без сброса каждая следующая попытка снова упрётся в тот же 404.
                        lookup.clearSourceUrl(existing.id(), existing.sourceUrl());
                        log.info("Сохранённая ссылка {} больше не отвечает, ищем заново", existing.sourceUrl());
                    } else {
                        log.info("Карточка {} недоступна ({}), ищем заново", existing.sourceUrl(), e.getMessage());
                    }
                }
            }
        }
        return search(row, queries, byName);
    }

    /** Перебор сайтов и запросов. Пустой результат — не найдено; ошибка сети уходит наверх. */
    private Located search(RowCandidate row, List<String> queries, boolean byName) throws IOException {
        IOException lastError = null;
        // По названию чужие сайты не опрашиваем: формулировки у поставщиков разные, совпадение будет случайным.
        List<SupplierSource> candidates = byName
                ? sources.forRoute(row.route()).map(List::of).orElse(List.of())
                : sources.inSearchOrder(row.route());
        for (SupplierSource source : candidates) {
            for (String query : queries) {
                try {
                    List<SearchHit> found = source.search(query);
                    List<SearchHit> hits = byName
                            ? HitMatcher.matchByName(row.nameText(), found)
                            : HitMatcher.match(row.skuCandidate(), row.modelCandidates(), found);
                    if (!hits.isEmpty()) {
                        return new Located(source, source.parse(hits.get(0).url()), hits);
                    }
                } catch (SupplierHttpException e) {
                    if (e.blocked()) {
                        throw e;
                    }
                    if (e.status() == 404) {
                        // Битая ссылка в выдаче или у сайта нет такого адреса поиска: это «не найдено», а не сбой.
                        log.info("{}: {}", source.site(), e.getMessage());
                    } else {
                        lastError = e;
                    }
                } catch (IOException e) {
                    lastError = e;
                }
            }
        }
        // Ошибка сети не должна превращаться в «товар не найден»: позиция получит ERROR и её можно повторить.
        if (lastError != null) {
            throw lastError;
        }
        return null;
    }

    // ---------- Результат ----------

    private void notFound(ImportItem item, RowCandidate row, ProductLookup.Existing existing, String message) {
        item.setSku(truncate(row.skuCandidate(), MAX_SKU));
        item.setName(truncate(row.nameText(), MAX_NAME));
        item.setMessage(message);
        if (existing == null) {
            item.setStatus(ImportItemStatus.NOT_FOUND);
            return;
        }
        // Товар у нас есть, цену на сайтах взять неоткуда: остаётся ввести вручную.
        item.setStatus(ImportItemStatus.FOUND);
        item.setDecision(ImportDecision.MANUAL_PRICE);
        item.setProductId(existing.id());
        item.setSku(truncate(existing.sku(), MAX_SKU));
        item.setName(truncate(existing.name(), MAX_NAME));
        item.setCurrentPrice(existing.price());
    }

    private static void reset(ImportItem item) {
        item.setDecision(null);
        item.setApproved(false);
        item.setRejected(false);
        item.setProductId(null);
        item.setSku(null);
        item.setName(null);
        item.setSourceUrl(null);
        item.setSourceSite(null);
        item.setCurrentPrice(null);
        item.setOfficialPrice(null);
        item.setProposedPrice(null);
        item.setFinalPrice(null);
        item.setPriceEvidence(null);
        item.setBreadcrumbs(null);
        item.setCategoryId(null);
        item.setCategoryProposal(null);
        item.setSpecs(null);
        item.setImageUrls(null);
        item.setDescription(null);
        item.setMessage(null);
    }

    /** HTML поставщика проходит через белый список Jsoup: чужую вёрстку и скрипты в шаблоны не пускаем. */
    static String buildDescription(String html, String extra, String baseUrl) {
        StringBuilder result = new StringBuilder();
        if (html != null && !html.isBlank()) {
            result.append(Jsoup.clean(html, baseUrl == null ? "" : baseUrl, Safelist.relaxed()));
        }
        if (extra != null && !extra.isBlank()) {
            result.append("<p>").append(escape(extra).replace("\n", "<br>")).append("</p>");
        }
        return result.length() == 0 ? null : result.toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String firstOrNull(List<String> list) {
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
