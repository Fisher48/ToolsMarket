package ru.fisher.ToolsMarket.supplierimport.category;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.repository.CategoryRepository;
import ru.fisher.ToolsMarket.supplierimport.model.CategoryProposal;

import java.util.List;
import java.util.Optional;

/**
 * Создаёт категории по предложениям резолвера и категорию «Прочие». Повторные вызовы с теми же именами
 * находят уже созданное, поэтому одинаковые предложения из разных позиций схлопываются.
 * Инварианты: товар кладётся только в категорию без подкатегорий, а подкатегория не создаётся
 * в категории, где уже лежат товары.
 */
@Component
@RequiredArgsConstructor
public class CategoryProvisioner {

    static final String OTHER_NAME = "Прочие";
    public static final String OTHER_TITLE = "prochie";
    private static final int MAX_NAME = 255;
    private static final int MAX_TITLE = 250;

    private final CategoryRepository categoryRepository;
    private final JdbcTemplate jdbc;

    /** Категория 0 уровня «Прочие» (лист): сюда падают позиции, которые не удалось сопоставить. */
    @Transactional
    public Category ensureOther() {
        return categoryRepository.findByTitle(OTHER_TITLE).orElseGet(() -> {
            Integer next = jdbc.queryForObject(
                    "SELECT COALESCE(MAX(sort_order), 0) + 1 FROM category WHERE parent_id IS NULL", Integer.class);
            Category other = newCategory(OTHER_NAME, OTHER_TITLE, null);
            other.setSortOrder(next == null ? 1 : next);
            return categoryRepository.save(other);
        });
    }

    /**
     * @return категория, в которую можно класть товар; пусто, если предложение нарушает инварианты
     *         (родитель не найден или занят товарами, одноимённая категория уже имеет подкатегории)
     */
    @Transactional
    public Optional<Category> createFromProposal(CategoryProposal proposal) {
        if (proposal == null || proposal.name() == null || proposal.name().isBlank()) {
            return Optional.empty();
        }
        Category parent;
        if (proposal.newRootName() != null && !proposal.newRootName().isBlank()) {
            parent = findRootByName(proposal.newRootName())
                    .orElseGet(() -> categoryRepository.save(
                            newCategory(proposal.newRootName().trim(), uniqueTitle(proposal.newRootName(), null), null)));
        } else if (proposal.parentId() != null) {
            parent = categoryRepository.findById(proposal.parentId()).orElse(null);
        } else {
            parent = null;
        }
        if (parent == null || productCount(parent.getId()) > 0) {
            return Optional.empty();
        }

        String key = CategoryNames.key(proposal.name());
        for (Category child : categoryRepository.findByParentId(parent.getId())) {
            if (CategoryNames.key(child.getName()).equals(key)) {
                boolean hasChildren = !categoryRepository.findByParentId(child.getId()).isEmpty();
                return hasChildren ? Optional.empty() : Optional.of(child);
            }
        }
        Category created = newCategory(proposal.name().trim(), uniqueTitle(proposal.name(), parent), parent);
        return Optional.of(categoryRepository.save(created));
    }

    private Optional<Category> findRootByName(String name) {
        String key = CategoryNames.key(name);
        List<Category> roots = categoryRepository.findByParentIsNull(Sort.by("id"));
        return roots.stream().filter(c -> CategoryNames.key(c.getName()).equals(key)).findFirst();
    }

    private int productCount(Long categoryId) {
        categoryRepository.flush();
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_category WHERE category_id = ?", Integer.class, categoryId);
        return count == null ? 0 : count;
    }

    private String uniqueTitle(String name, Category parent) {
        String base = Slugs.of(name);
        if (base.isEmpty()) {
            base = "category";
        }
        if (!categoryRepository.existsByTitle(base)) {
            return base;
        }
        if (parent != null) {
            base = truncate(parent.getTitle() + "_" + base, MAX_TITLE - 8);
            if (!categoryRepository.existsByTitle(base)) {
                return base;
            }
        }
        for (int i = 2; ; i++) {
            String candidate = base + "_" + i;
            if (!categoryRepository.existsByTitle(candidate)) {
                return candidate;
            }
        }
    }

    private static Category newCategory(String name, String title, Category parent) {
        Category category = new Category();
        category.setName(truncate(name, MAX_NAME));
        category.setTitle(title);
        category.setParent(parent);
        category.setSortOrder(0);
        return category;
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
