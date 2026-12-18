package ru.fisher.ToolsMarket.supplierimport;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryNode;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryProvisioner;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryResolution;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryResolver;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTree;
import ru.fisher.ToolsMarket.supplierimport.category.CategoryTreeLoader;
import ru.fisher.ToolsMarket.supplierimport.model.*;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportItemRepository;
import ru.fisher.ToolsMarket.supplierimport.repository.ImportJobRepository;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** Просмотр и правка черновика: фильтры, цена, утверждение и отклонение, предложения категорий. */
@Service
@RequiredArgsConstructor
public class ImportItemService {

    public static final int PAGE_SIZE = 100;
    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999");
    /** Что можно утвердить одной кнопкой: решения, у которых цена уже есть. */
    private static final Set<ImportDecision> BULK_APPROVABLE =
            EnumSet.of(ImportDecision.NEEDS_APPROVAL, ImportDecision.NEW_NEEDS_APPROVAL);

    public record ItemFilter(ImportDecision decision, ImportItemStatus status, Route route) {
    }

    /** Краткая карточка позиции для подсказки у новой категории. */
    public record ProposalItem(int rowNum, String name, BigDecimal price) {
    }

    public record ProposalGroup(CategoryProposal proposal, String parentName, long count,
                                List<ProposalItem> items) {
    }

    /** Вариант ручного выбора: существующая категория каталога с полным путём для подписи. */
    public record CategoryOption(Long id, String label) {
    }

    /** Сводная причина по статусу (например, «Товар не найден на сайтах поставщиков»). */
    public record ReasonCount(String reason, long count) {
    }

    public record JobSummary(Map<ImportItemStatus, Long> byStatus,
                             Map<ImportDecision, Long> byDecision,
                             long applied,
                             List<ProposalGroup> proposals,
                             List<ReasonCount> notFoundReasons) {
    }

    private final ImportItemRepository items;
    private final CategoryRepository categories;
    private final ImportJobRepository jobs;
    private final CategoryTreeLoader treeLoader;
    private final CategoryResolver categoryResolver;
    private final ItemProcessor processor;

    /** Сколько позиций задания уже записано в каталог: ход применения. */
    public long appliedCount(Long jobId) {
        return items.countByJobIdAndAppliedAtIsNotNull(jobId);
    }

    /** Знаменатель хода применения: найденные позиции. После применения статус остаётся FOUND. */
    public long foundCount(Long jobId) {
        return items.countByJobIdAndStatus(jobId, ImportItemStatus.FOUND);
    }

    public Page<ImportItem> page(Long jobId, ItemFilter filter, int page) {
        Specification<ImportItem> spec = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("jobId"), jobId));
            if (filter.decision() != null) {
                predicates.add(cb.equal(root.get("decision"), filter.decision()));
            }
            if (filter.status() != null) {
                predicates.add(cb.equal(root.get("status"), filter.status()));
            }
            if (filter.route() != null) {
                predicates.add(cb.equal(root.get("route"), filter.route()));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return items.findAll(spec, PageRequest.of(Math.max(page, 0), PAGE_SIZE, Sort.by("rowNum")));
    }

    public JobSummary summary(Long jobId) {
        Map<ImportItemStatus, Long> byStatus = new EnumMap<>(ImportItemStatus.class);
        for (Object[] row : items.countByStatus(jobId)) {
            byStatus.put((ImportItemStatus) row[0], (Long) row[1]);
        }
        Map<ImportDecision, Long> byDecision = new EnumMap<>(ImportDecision.class);
        for (Object[] row : items.countByDecision(jobId)) {
            byDecision.put((ImportDecision) row[0], (Long) row[1]);
        }
        Map<CategoryProposal, List<ImportItem>> grouped = new LinkedHashMap<>();
        for (ImportItem item : items.findWithProposal(jobId)) {
            if (item.getCategoryProposal().accepted()) {
                continue;
            }
            grouped.computeIfAbsent(item.getCategoryProposal(), key -> new ArrayList<>()).add(item);
        }
        List<ProposalGroup> groups = grouped.entrySet().stream()
                .map(e -> new ProposalGroup(e.getKey(), parentName(e.getKey()), e.getValue().size(),
                        e.getValue().stream().map(ImportItemService::preview).toList()))
                .toList();
        return new JobSummary(byStatus, byDecision, items.countByJobIdAndAppliedAtIsNotNull(jobId), groups,
                notFoundReasons(jobId));
    }

    /** Топ причин «не найдено»: по ним видно, чего не хватает — сайта, артикула в строке или карточки на сайте. */
    private List<ReasonCount> notFoundReasons(Long jobId) {
        return items.countByMessage(jobId, ImportItemStatus.NOT_FOUND).stream()
                .limit(10)
                .map(row -> new ReasonCount(row[0] == null ? "Без причины" : (String) row[0], (Long) row[1]))
                .toList();
    }

    private static ProposalItem preview(ImportItem item) {
        String name = item.getName() != null ? item.getName() : item.getRawText();
        BigDecimal price = item.getFinalPrice() != null ? item.getFinalPrice() : item.getProposedPrice();
        return new ProposalItem(item.getRowNum(), name, price);
    }

    /** Названия категорий для таблицы (одним запросом). */
    public Map<Long, String> categoryNames(Collection<Long> ids) {
        Set<Long> unique = new HashSet<>(ids);
        unique.remove(null);
        Map<Long, String> names = new HashMap<>();
        for (Category category : categories.findAllById(unique)) {
            names.put(category.getId(), category.getName());
        }
        return names;
    }

    /**
     * Действие над позицией из строки таблицы.
     *
     * @param action save | approve | reject | reset
     * @param priceText введённая цена; пусто — не менять
     */
    @Transactional
    public void act(Long jobId, Long itemId, String action, String priceText) {
        ImportItem item = items.findById(itemId)
                .filter(i -> jobId.equals(i.getJobId()))
                .orElseThrow(() -> new ImportValidationException("Позиция не найдена"));
        if (item.getAppliedAt() != null) {
            throw new ImportValidationException("Позиция уже применена");
        }
        if (item.getStatus() != ImportItemStatus.FOUND) {
            throw new ImportValidationException("Эту позицию нельзя менять: " + item.getStatus().getLabel());
        }
        BigDecimal price = parsePrice(priceText);
        if (price != null) {
            item.setFinalPrice(price);
        }
        switch (action == null ? "" : action) {
            case "save" -> {
            }
            case "approve" -> {
                if (item.getFinalPrice() == null) {
                    throw new ImportValidationException("Укажите цену перед утверждением");
                }
                item.setApproved(true);
                item.setRejected(false);
            }
            case "reject" -> {
                item.setRejected(true);
                item.setApproved(false);
            }
            case "reset" -> {
                item.setApproved(false);
                item.setRejected(false);
                item.setFinalPrice(item.getProposedPrice());
            }
            default -> throw new ImportValidationException("Неизвестное действие: " + action);
        }
        items.save(item);
    }

    /**
     * Привязывает позицию к карточке по ссылке, которую админ нашёл вручную: цена, категория и характеристики
     * берутся из этой карточки, решение всегда требует согласования. Сеть не держит транзакцию — метод без неё.
     */
    public void linkSourceUrl(Long jobId, Long itemId, String url) throws IOException {
        if (url == null || url.isBlank()) {
            throw new ImportValidationException("Укажите ссылку на карточку товара");
        }
        ImportJobStatus status = jobs.statusOf(jobId);
        if (status == null || status.isActive()) {
            throw new ImportValidationException("Дождитесь окончания текущей операции");
        }
        ImportItem item = items.findById(itemId)
                .filter(i -> jobId.equals(i.getJobId()))
                .orElseThrow(() -> new ImportValidationException("Позиция не найдена"));
        if (item.getAppliedAt() != null) {
            throw new ImportValidationException("Позиция уже применена");
        }
        if (item.getStatus() != ImportItemStatus.NOT_FOUND
                && item.getStatus() != ImportItemStatus.ERROR
                && item.getDecision() != ImportDecision.MANUAL_PRICE) {
            throw new ImportValidationException(
                    "Ссылку можно указать только для позиции «Не найдено», «Ошибка» или «Нужна цена»");
        }
        processor.processFromUrl(item, treeLoader.load(), url.trim());
        items.save(item);
    }

    /** Утверждает все найденные позиции с выбранным решением, у которых есть цена. */
    @Transactional
    public int approveAll(Long jobId, ImportDecision decision) {
        if (decision == null || !BULK_APPROVABLE.contains(decision)) {
            throw new ImportValidationException("Массово можно утверждать только позиции «Нужно согласовать»");
        }
        return items.approveAll(jobId, ImportItemStatus.FOUND, List.of(decision));
    }

    /** Листья каталога, куда можно положить товар, и «Прочие»: варианты ручного выбора категории. */
    @Transactional(readOnly = true)
    public List<CategoryOption> categoryOptions() {
        CategoryTree tree = treeLoader.load();
        Long otherId = otherCategoryId();
        return tree.all().stream()
                .filter(node -> isPlaceable(tree, node, otherId))
                .map(node -> new CategoryOption(node.id(), pathLabel(tree, node)))
                .sorted(Comparator.comparing(CategoryOption::label, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * Категории, внутри которых можно создать предложенную: без собственных товаров.
     * Корневые и не-листовые тоже подходят — подкатегорию можно создать в любой незанятой категории.
     */
    @Transactional(readOnly = true)
    public List<CategoryOption> proposalParentOptions() {
        CategoryTree tree = treeLoader.load();
        Long otherId = otherCategoryId();
        return tree.all().stream()
                .filter(node -> node.productCount() == 0)
                .filter(node -> !Objects.equals(node.id(), otherId))
                .map(node -> new CategoryOption(node.id(), pathLabel(tree, node)))
                .sorted(Comparator.comparing(CategoryOption::label, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * Подтверждает предложение и скрывает его из сводки до общего «Применить».
     * Если выбран родитель, предложение переносится внутрь него; иначе остаётся как было.
     */
    @Transactional
    public int acceptProposal(Long jobId, CategoryProposal proposal, Long targetParentId) {
        ImportJobStatus status = jobs.statusOf(jobId);
        if (status == null || status.isActive()) {
            throw new ImportValidationException("Дождитесь окончания текущей операции");
        }
        if (proposal == null) {
            throw new ImportValidationException("Предложение категории не найдено");
        }
        CategoryProposal replacement = proposal;
        if (targetParentId != null) {
            CategoryTree tree = treeLoader.load();
            CategoryNode parent = tree.find(targetParentId)
                    .orElseThrow(() -> new ImportValidationException("Категория не найдена"));
            if (parent.productCount() > 0) {
                throw new ImportValidationException(
                        "В выбранной категории уже есть товары: подкатегорию в ней не создаём");
            }
            if (Objects.equals(parent.id(), otherCategoryId())) {
                throw new ImportValidationException("В «Прочие» нельзя создавать подкатегории");
            }
            replacement = CategoryProposal.under(parent.id(), proposal.name());
        }
        replacement = replacement.asAccepted();

        List<ImportItem> matching = items.findWithProposal(jobId).stream()
                .filter(i -> proposal.sameTarget(i.getCategoryProposal()))
                .toList();
        CategoryProposal accepted = replacement;
        matching.forEach(i -> i.setCategoryProposal(accepted));
        items.saveAll(matching);
        return matching.size();
    }

    /**
     * Заменяет предложенную новую категорию существующей: все ещё не применённые товары этой группы
     * попадут в выбранную категорию, а новая категория создаваться не будет.
     */
    @Transactional
    public int assignProposalCategory(Long jobId, CategoryProposal proposal, Long categoryId) {
        ImportJobStatus status = jobs.statusOf(jobId);
        if (status == null || status.isActive()) {
            throw new ImportValidationException("Дождитесь окончания текущей операции");
        }
        if (proposal == null) {
            throw new ImportValidationException("Предложение категории не найдено");
        }
        if (categoryId == null) {
            throw new ImportValidationException("Выберите нашу категорию");
        }
        CategoryTree tree = treeLoader.load();
        CategoryNode target = tree.find(categoryId)
                .orElseThrow(() -> new ImportValidationException("Категория не найдена"));
        if (!isPlaceable(tree, target, otherCategoryId())) {
            throw new ImportValidationException("В выбранную категорию нельзя положить товар: выберите лист каталога");
        }
        List<ImportItem> matching = items.findWithProposal(jobId).stream()
                .filter(i -> proposal.sameTarget(i.getCategoryProposal()))
                .toList();
        matching.forEach(i -> {
            i.setCategoryId(categoryId);
            i.setCategoryProposal(null);
        });
        items.saveAll(matching);
        return matching.size();
    }

    /** Отклоняет предложение категории: такие товары попадут в «Прочие». */
    @Transactional
    public int rejectProposal(Long jobId, CategoryProposal proposal) {
        return replaceProposal(jobId, proposal, null);
    }

    @Transactional
    public int renameProposal(Long jobId, CategoryProposal proposal, String newName) {
        if (newName == null || newName.isBlank() || newName.trim().length() > 255) {
            throw new ImportValidationException("Название категории: от 1 до 255 символов");
        }
        return replaceProposal(jobId, proposal,
                new CategoryProposal(proposal.parentId(), newName.trim(), proposal.newRootName()));
    }

    /**
     * Подбирает категории заново по сохранённым крошкам, без запросов к сайтам. Нужно, когда в каталоге появились
     * категории или изменились правила сопоставления. Затрагивает только новые, ещё не применённые товары;
     * ручные решения по категориям (отклонённые, переименованные предложения и выбранные вручную категории)
     * сбрасываются.
     *
     * @return сколько позиций изменилось
     */
    @Transactional
    public int recategorize(Long jobId) {
        ImportJobStatus status = jobs.statusOf(jobId);
        if (status == null || status.isActive()) {
            throw new ImportValidationException("Дождитесь окончания текущей операции");
        }
        CategoryTree tree = treeLoader.load();
        List<ImportItem> changed = new ArrayList<>();
        for (ImportItem item : items.findByJobIdAndStatusAndAppliedAtIsNullOrderByRowNumAsc(jobId, ImportItemStatus.FOUND)) {
            if (item.getProductId() != null || item.getBreadcrumbs() == null || item.getBreadcrumbs().isEmpty()) {
                continue;
            }
            CategoryResolution resolution = categoryResolver.resolve(item.getBreadcrumbs(), tree);
            if (Objects.equals(resolution.categoryId(), item.getCategoryId())
                    && Objects.equals(resolution.proposal(), item.getCategoryProposal())) {
                continue;
            }
            item.setCategoryId(resolution.categoryId());
            item.setCategoryProposal(resolution.proposal());
            item.setMessage(messageWithCategoryNote(item.getMessage(), resolution));
            changed.add(item);
        }
        items.saveAll(changed);
        return changed.size();
    }

    /** Убирает прежнюю причину «товар попадёт в «Прочие»» и добавляет новую, если она ещё актуальна. */
    private static String messageWithCategoryNote(String message, CategoryResolution resolution) {
        List<String> parts = new ArrayList<>();
        if (message != null) {
            for (String part : message.split("; ")) {
                if (!part.isBlank() && !part.endsWith(CategoryResolution.OTHER_SUFFIX)) {
                    parts.add(part);
                }
            }
        }
        if (resolution.isOther() && resolution.note() != null) {
            parts.add(resolution.otherNote());
        }
        return parts.isEmpty() ? null : String.join("; ", parts);
    }

    private int replaceProposal(Long jobId, CategoryProposal proposal, CategoryProposal replacement) {
        List<ImportItem> matching = items.findWithProposal(jobId).stream()
                .filter(i -> proposal.sameTarget(i.getCategoryProposal()))
                .toList();
        // Новый объект, а не правка старого: иначе Hibernate не увидит изменения JSON-поля.
        matching.forEach(i -> i.setCategoryProposal(replacement));
        items.saveAll(matching);
        return matching.size();
    }

    private Long otherCategoryId() {
        return categories.findByTitle(CategoryProvisioner.OTHER_TITLE).map(Category::getId).orElse(null);
    }

    private static boolean isPlaceable(CategoryTree tree, CategoryNode node, Long otherId) {
        return tree.isLeaf(node) && (node.parentId() != null || Objects.equals(node.id(), otherId));
    }

    private static String pathLabel(CategoryTree tree, CategoryNode node) {
        List<String> names = new ArrayList<>();
        for (CategoryNode ancestor : tree.ancestorsOf(node)) {
            names.add(ancestor.name());
        }
        Collections.reverse(names);
        names.add(node.name());
        return String.join(" / ", names);
    }

    private String parentName(CategoryProposal proposal) {
        if (proposal.newRootName() != null) {
            return "новая категория «" + proposal.newRootName() + "»";
        }
        if (proposal.parentId() == null) {
            return "корень каталога";
        }
        return categories.findById(proposal.parentId()).map(Category::getName).orElse("категория №" + proposal.parentId());
    }

    /** Цена из поля ввода: пробелы и запятая допустимы; пусто — null. */
    public static BigDecimal parsePrice(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.replaceAll("[\\s\\u00A0]", "").replace(',', '.');
        BigDecimal price;
        try {
            price = new BigDecimal(normalized);
        } catch (NumberFormatException e) {
            throw new ImportValidationException("Цена должна быть числом: " + text);
        }
        if (price.signum() <= 0) {
            throw new ImportValidationException("Цена должна быть больше нуля");
        }
        if (price.stripTrailingZeros().scale() > 2) {
            throw new ImportValidationException("В цене не больше двух знаков после запятой");
        }
        if (price.compareTo(MAX_PRICE) > 0) {
            throw new ImportValidationException("Цена слишком большая");
        }
        return price.setScale(2, RoundingMode.UNNECESSARY);
    }
}
