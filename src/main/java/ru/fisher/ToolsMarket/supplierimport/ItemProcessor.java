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
import ru.fisher.ToolsMarket.supplierimport.http.BlockedSources;
import ru.fisher.ToolsMarket.supplierimport.http.SupplierHttpException;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.price.PricePolicy;
import ru.fisher.ToolsMarket.supplierimport.source.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Обрабатывает одну позицию списка: ищет товар у нас, находит карточку на сайте поставщика,
 * определяет цену, категорию и характеристики. Результат пишется только в поля {@link ImportItem};
 * каталог не меняется (это делает {@link ItemApplier} после согласования).
 * <p>
 * Не сохраняет позицию и не глотает блокировку сайта: {@link SupplierHttpException#blocked()} уходит наверх,
 * чтобы раннер пометил позицию ошибкой. Заблокированный сайт пропускается до конца текущего прогона.
 */
@Slf4j
@Component
public class ItemProcessor {

    private static final int MAX_NAME = 512;
    private static final int MAX_SKU = 100;
    private static final int MAX_MODEL_QUERIES = 2;
    private static final int MAX_SPEC_CANDIDATES = 8;
    private static final String SPEC_NOTE = "Выбрано по характеристикам, название на сайте отличается";
    private static final String SPEC_NOT_FOUND = "Не удалось однозначно сопоставить карточку по характеристикам";

    private final RowClassifier classifier;
    private final SupplierSources sources;
    private final SupplierNameResolver nameResolver;
    private final ProductLookup lookup;
    private final PricePolicy pricePolicy;
    private final SpecNormalizer specNormalizer;
    private final CategoryResolver categoryResolver;
    private final int maxImages;

    public ItemProcessor(RowClassifier classifier,
                         SupplierSources sources,
                         SupplierNameResolver nameResolver,
                         ProductLookup lookup,
                         PricePolicy pricePolicy,
                         SpecNormalizer specNormalizer,
                         CategoryResolver categoryResolver,
                         @Value("${app.supplier-import.max-images:10}") int maxImages) {
        this.classifier = classifier;
        this.sources = sources;
        this.nameResolver = nameResolver;
        this.lookup = lookup;
        this.pricePolicy = pricePolicy;
        this.specNormalizer = specNormalizer;
        this.categoryResolver = categoryResolver;
        this.maxImages = maxImages;
    }

    /** Найденная карточка и все подходящие результаты поиска (больше одного — совпадение неоднозначно). */
    private record Located(SupplierSource source, SupplierProduct product, List<SearchHit> hits, boolean specsMatched) {
        Located(SupplierSource source, SupplierProduct product, List<SearchHit> hits) {
            this(source, product, hits, false);
        }

        boolean ambiguous() {
            return hits.size() > 1;
        }
    }

    private record SearchResult(Located located, String reason) {
        static SearchResult found(Located located) {
            return new SearchResult(located, null);
        }

        static SearchResult missing(String reason) {
            return new SearchResult(null, reason);
        }
    }

    private record SpecMatch(Located located, boolean ambiguous, IOException error) {
    }

    public void process(ImportItem item, CategoryTree tree) throws IOException {
        process(item, tree, new BlockedSources());
    }

    public void process(ImportItem item, CategoryTree tree, BlockedSources blockedSources) throws IOException {
        reset(item);
        RowCandidate row = classifier.classify(item.getRowNum(), item.getRawText(),
                item.getSourceSku(), item.isSourceSkuIsModel());
        item.setRoute(row.route());
        applySourceRow(item, row);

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
        SearchResult result = locate(row, existing, queries, byName, blockedSources);
        // Артикул мог не совпасть с сайтом (или модель распознана неверно), а название — совпасть.
        // Сначала пробуем найти SKU по названию в фиде hanskonner.ru (Sturm!/Энергомаш и Hanskonner),
        // затем ищем уже по SKU на нужном сайте. Найденное по названию всегда отправляем на согласование.
        boolean matchedByName = byName;
        if (result.located() == null && byName) {
            ResolvedAttempt resolved = searchByResolvedName(row, existing, blockedSources);
            existing = resolved.existing();
            if (resolved.result() != null) {
                result = resolved.result();
                matchedByName = true;
            }
        }
        if (result.located() == null && !byName) {
            ResolvedAttempt resolved = searchByResolvedName(row, existing, blockedSources);
            existing = resolved.existing();
            if (resolved.result() != null) {
                result = resolved.result();
                matchedByName = true;
            }
        }
        if (result.located() == null && !byName) {
            List<String> nameQueries = nameQueries(row);
            if (!nameQueries.isEmpty()) {
                result = search(row, nameQueries, true, blockedSources);
                matchedByName = result.located() != null;
            }
        }
        if (result.located() == null) {
            notFound(item, row, existing, result.reason() != null ? result.reason() : existing == null
                    ? "Товар не найден на сайтах поставщиков"
                    : "Товар есть в базе, но карточка на сайтах поставщиков не найдена: цену нужно ввести вручную");
            return;
        }
        // Если артикул не совпал, по названию нельзя брать первую из нескольких карточек:
        // это уже не неоднозначное совпадение по артикулу, а другая позиция.
        if (matchedByName && row.skuCandidate() != null && result.located().ambiguous()) {
            notFound(item, row, existing,
                    "Артикул не найден, а по названию несколько карточек — выберите вручную");
            return;
        }
        Located located = result.located();
        String matchNote = located.specsMatched() ? SPEC_NOTE
                : matchedByName ? "Сопоставлено по названию, а не по артикулу"
                : row.skuCandidate() != null ? null : "Сопоставлено по модели, а не по артикулу";
        boolean articleNameFallback = matchedByName && row.skuCandidate() != null;
        fill(item, tree, row, existing, located, located.ambiguous() || row.skuCandidate() == null || matchedByName, matchNote);
        // Артикул в строке был, но карточка нашлась только по названию: даже при той же цене
        // привязку нельзя применять без проверки админом.
        if ((articleNameFallback || matchedByName) && item.getDecision() == ImportDecision.UNCHANGED) {
            item.setDecision(ImportDecision.NEEDS_APPROVAL);
        }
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
        RowCandidate row = classifier.classify(item.getRowNum(), item.getRawText(),
                item.getSourceSku(), item.isSourceSkuIsModel());
        item.setRoute(row.route());
        applySourceRow(item, row);
        Located located = new Located(source, product, List.of());
        ProductLookup.Existing existing = findExisting(item, row).orElse(null);
        fill(item, tree, row, existing, located, true, "Карточка указана вручную");
        // Ручная привязка не должна применяться сама, даже если цена не изменилась.
        if (item.getDecision() == ImportDecision.UNCHANGED) {
            item.setDecision(ImportDecision.NEEDS_APPROVAL);
        }
    }

    private record ResolvedAttempt(SearchResult result, ProductLookup.Existing existing) {
    }

    /**
     * Пытается определить SKU по названию через фид hanskonner.ru и найти по нему карточку.
     * Ошибка загрузки фида не должна ломать обычный поиск по названию: возвращаем «не найдено».
     */
    private ResolvedAttempt searchByResolvedName(RowCandidate row, ProductLookup.Existing existing,
                                                 BlockedSources blockedSources) throws IOException {
        if (row.route() != Route.HANSKONNER && row.route() != Route.STURM) {
            return new ResolvedAttempt(null, existing);
        }
        SupplierNameResolver.Resolution resolution;
        try {
            resolution = nameResolver.resolve(row.route(), row.nameText());
        } catch (IOException e) {
            log.info("{}: не удалось загрузить фид hanskonner.ru для поиска по названию: {}",
                    row.route(), e.getMessage());
            return new ResolvedAttempt(null, existing);
        }
        if (resolution == null || !resolution.unique()) {
            return new ResolvedAttempt(null, existing);
        }
        RowCandidate resolvedRow = row.withSku(resolution.sku());
        ProductLookup.Existing resolvedExisting = existing != null
                ? existing : findExisting(resolvedRow).orElse(null);
        SearchResult result = locate(resolvedRow, resolvedExisting, List.of(resolution.sku()), false, blockedSources);
        SearchResult found = result.located() != null ? result : null;
        return new ResolvedAttempt(found, resolvedExisting);
    }

    /** Заполняет позицию по найденной карточке. */
    private void fill(ImportItem item, CategoryTree tree, RowCandidate row, ProductLookup.Existing existing,
                      Located located, boolean forceApproval, String matchNote) throws IOException {
        SupplierProduct product = located.product();
        if (existing == null) {
            existing = lookup.bySku(product.sku()).or(() -> lookup.bySourceUrl(product.url())).orElse(null);
        }

        PriceResult price = resolvePrice(row, located);
        List<String> notes = new ArrayList<>();
        if (located.ambiguous()) {
            notes.add("Найдено несколько карточек: " + String.join(", ", located.hits().stream().map(SearchHit::url).toList())
                    + ". Взята первая");
        }
        if (matchNote != null) {
            notes.add(matchNote);
        }
        if (price.note() != null) {
            notes.add(price.note());
        }

        item.setStatus(ImportItemStatus.FOUND);
        item.setSourceUrl(truncate(product.url(), 1024));
        item.setSourceSite(product.site());
        item.setSourceName(truncate(product.name(), MAX_NAME));
        item.setBreadcrumbs(product.breadcrumbs());
        List<String> images = product.imageUrls() == null ? List.of()
                : product.imageUrls().stream().limit(maxImages).toList();
        item.setImageUrls(images);

        NormalizedSpecs specs = specNormalizer.normalize(product.specs());
        item.setSpecs(specs.specs());
        item.setDescription(buildDescription(product.description(), specs.extraDescription(), product.url()));

        item.setOfficialPrice(price.official() ? price.price() : null);
        item.setProposedPrice(price.price());
        item.setFinalPrice(price.price());
        item.setPriceEvidence(price.evidence().isEmpty() ? null : price.evidence());

        ImportDecision decision;
        if (existing != null) {
            item.setProductId(existing.id());
            item.setSku(truncate(existing.sku(), MAX_SKU));
            item.setName(truncate(existing.name(), MAX_NAME));
            item.setCurrentPrice(existing.price());
            decision = pricePolicy.decideForExisting(existing.price(), price.price(), price.official());
            if (forceApproval && decision == ImportDecision.AUTO_UPDATE) {
                decision = ImportDecision.NEEDS_APPROVAL;
            }
            if (located.ambiguous() && decision == ImportDecision.UNCHANGED) {
                decision = ImportDecision.NEEDS_APPROVAL;
            }
        } else {
            item.setSku(truncate(firstNonBlank(product.sku(), row.skuCandidate(), firstOrNull(row.modelCandidates())), MAX_SKU));
            item.setName(truncate(product.name(), MAX_NAME));
            decision = pricePolicy.decideForNew(price.price(), price.official());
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

    private record PriceResult(BigDecimal price, boolean official, List<PriceOffer> evidence, String note) {
    }

    /**
     * Цена карточки. Резервную цену с чужих сайтов не ищем: нет цены на сайте — ручной ввод.
     * Для BRAIT цена всегда ручная.
     */
    private PriceResult resolvePrice(RowCandidate row, Located located) {
        SupplierProduct product = located.product();
        if (row.route() == Route.BRAIT) {
            return new PriceResult(null, false, List.of(), "Цена на fdbrait.ru не показывается, укажите вручную");
        }
        BigDecimal found = product.price();
        boolean official = sources.isOfficialPrice(row.route(), located.source())
                && isOfficialPrice(product);
        String priceSite = firstNonBlank(product.priceSite(), product.site());
        String priceUrl = firstNonBlank(product.priceUrl(), product.url());
        if (found != null && found.signum() > 0) {
            List<PriceOffer> evidence = List.of(new PriceOffer(priceSite, priceUrl, found));
            return new PriceResult(found, official, evidence,
                    official ? null : "Цена с неофициального сайта " + priceSite);
        }
        return new PriceResult(null, false, List.of(), "Сайт не показывает цену, укажите вручную");
    }

    /** Официальная цена — цена «своего» сайта, а не 100del или чужого домена. */
    private static boolean isOfficialPrice(SupplierProduct product) {
        if (product.officialPrice() != null && product.officialPrice().signum() > 0) {
            return true;
        }
        return product.priceSite() == null || product.priceSite().equalsIgnoreCase(product.site());
    }

    // ---------- Поиск ----------

    /** Запросы к сайтам: артикул, а без него до двух моделей. */
    private List<String> queries(RowCandidate row) {
        if (row.skuCandidate() != null) {
            return List.of(row.skuCandidate());
        }
        return row.modelCandidates().stream().limit(MAX_MODEL_QUERIES).toList();
    }

    /** Запросы по названию: полное без упаковки и ядро без скобочных уточнений. */
    private List<String> nameQueries(RowCandidate row) {
        if (sources.searchSources(row.route()).isEmpty() || !HitMatcher.isUsableName(row.nameText())) {
            return List.of();
        }
        List<String> names = row.route() == Route.NUMBER_ONE
                ? List.of(HitMatcher.coreName(row.nameText()))
                : List.of(HitMatcher.stripPackaging(row.nameText()), HitMatcher.coreName(row.nameText()));
        List<String> result = new ArrayList<>();
        for (String name : names) {
            if (HitMatcher.isUsableName(name)) {
                String query = row.route() == Route.KRATON ? HitMatcher.withDiameterSign(name) : name;
                if (!result.contains(query)) {
                    result.add(query);
                }
            }
        }
        return result;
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

    private SearchResult locate(RowCandidate row, ProductLookup.Existing existing, List<String> queries, boolean byName,
                                BlockedSources blockedSources) throws IOException {
        // Повторный импорт: ссылка на карточку уже известна, поиск не нужен.
        if (existing != null && existing.sourceUrl() != null) {
            Optional<SupplierSource> known = sources.forUrl(existing.sourceUrl());
            if (known.isPresent() && !blockedSources.isBlocked(known.get().site())) {
                try {
                    return SearchResult.found(new Located(known.get(), known.get().parse(existing.sourceUrl()), List.of()));
                } catch (SupplierHttpException e) {
                    if (e.blocked()) {
                        blockedSources.block(known.get().site(), e.getMessage());
                        log.info("Сохранённая карточка {} заблокирована ({}), ищем заново",
                                existing.sourceUrl(), e.getMessage());
                    } else if (e.status() == 404) {
                        // Ссылка протухла: без сброса каждая следующая попытка снова упрётся в тот же 404.
                        lookup.clearSourceUrl(existing.id(), existing.sourceUrl());
                        log.info("Сохранённая ссылка {} больше не отвечает, ищем заново", existing.sourceUrl());
                    } else {
                        log.info("Карточка {} недоступна ({}), ищем заново", existing.sourceUrl(), e.getMessage());
                    }
                }
            }
        }
        return search(row, queries, byName, blockedSources);
    }

    /** Перебор сайтов и запросов. Неоднозначность — не найдено; ошибка сети уходит наверх. */
    private SearchResult search(RowCandidate row, List<String> queries, boolean byName,
                                BlockedSources blockedSources) throws IOException {
        IOException lastError = null;
        String blockedReason = null;
        boolean specsAmbiguous = false;
        // Свой сайт маршрута; для OTHER своего сайта нет, поэтому опрашиваются все.
        List<SupplierSource> candidates = sources.searchSources(row.route());
        for (SupplierSource source : candidates) {
            if (blockedSources.isBlocked(source.site())) {
                blockedReason = blockedSources.reasonFor(source.site());
                if (blockedReason == null) {
                    blockedReason = "Сайт " + source.site() + " заблокирован";
                }
                log.info("{}: сайт заблокирован в этом прогоне, поиск пропущен", source.site());
                continue;
            }
            boolean specFallback = byName && source.route() == Route.BOHRER;
            Map<String, SupplierProduct> parsed = specFallback ? new HashMap<>() : Map.of();
            Set<String> skipped = specFallback ? new HashSet<>() : Set.of();
            for (String query : queries) {
                try {
                    List<SearchHit> found = source.search(query);
                    List<SearchHit> hits = byName
                            ? HitMatcher.matchByName(query, found)
                            : HitMatcher.match(row.skuCandidate(), row.modelCandidates(), found);
                    if (!hits.isEmpty()) {
                        if (hits.size() == 1 || !specFallback) {
                            return SearchResult.found(new Located(source, source.parse(hits.get(0).url()), hits));
                        }
                    }
                    if (specFallback) {
                        SpecMatch spec = matchBySpecs(row, source, found, parsed, skipped);
                        if (spec.error() != null) {
                            lastError = spec.error();
                        }
                        if (spec.located() != null) {
                            return SearchResult.found(spec.located());
                        }
                        specsAmbiguous |= spec.ambiguous();
                    }
                } catch (SupplierHttpException e) {
                    if (e.blocked()) {
                        blockedSources.block(source.site(), e.getMessage());
                        blockedReason = e.getMessage();
                        log.info("{}: {}", source.site(), e.getMessage());
                        break;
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
        if (blockedReason != null) {
            throw new SupplierHttpException(403, true, blockedReason + ". Поиск на сайте пропущен");
        }
        return SearchResult.missing(specsAmbiguous ? SPEC_NOT_FOUND : null);
    }

    private SpecMatch matchBySpecs(RowCandidate row, SupplierSource source, List<SearchHit> hits,
                                   Map<String, SupplierProduct> parsed, Set<String> skipped) throws IOException {
        List<SupplierProduct> products = new ArrayList<>();
        List<SearchHit> parsedHits = new ArrayList<>();
        IOException lastError = null;
        for (SearchHit hit : HitMatcher.sortByTitleCoverage(row.nameText(), hits)) {
            if (parsedHits.size() >= MAX_SPEC_CANDIDATES) {
                break;
            }
            String url = hit.url();
            if (skipped.contains(url)) {
                continue;
            }
            SupplierProduct product = parsed.get(url);
            if (product == null) {
                try {
                    product = source.parse(url);
                } catch (SupplierHttpException e) {
                    if (e.blocked()) {
                        throw e;
                    }
                    if (e.status() == 404) {
                        skipped.add(url);
                        continue;
                    }
                    lastError = e;
                    continue;
                } catch (IOException e) {
                    lastError = e;
                    continue;
                }
                parsed.put(url, product);
            }
            parsedHits.add(hit);
            products.add(product);
        }
        if (products.isEmpty()) {
            return new SpecMatch(null, false, lastError);
        }
        List<SupplierProduct> matched = HitMatcher.matchByNameWithSpecs(row.nameText(), products);
        if (matched.size() != 1) {
            return new SpecMatch(null, true, lastError);
        }
        SupplierProduct winner = matched.get(0);
        Map<String, SearchHit> byUrl = new HashMap<>();
        for (SearchHit hit : parsedHits) {
            byUrl.put(hit.url(), hit);
        }
        SearchHit winnerHit = byUrl.getOrDefault(winner.url(), parsedHits.get(0));
        return new SpecMatch(new Located(source, winner, List.of(winnerHit), true), false, lastError);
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

    private static void applySourceRow(ImportItem item, RowCandidate row) {
        item.setSourceSku(row.sourceSku());
        item.setSourceSkuIsModel(row.sourceSkuIsModel());
    }

    private static void reset(ImportItem item) {
        item.setDecision(null);
        item.setApproved(false);
        item.setRejected(false);
        item.setProductId(null);
        item.setSku(null);
        item.setName(null);
        item.setSourceName(null);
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
