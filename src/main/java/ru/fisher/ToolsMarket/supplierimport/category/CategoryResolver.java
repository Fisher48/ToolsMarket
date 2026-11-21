package ru.fisher.ToolsMarket.supplierimport.category;

import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.CategoryProposal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Сопоставляет хлебные крошки сайта поставщика с нашим деревом категорий. Ничего не создаёт и не пишет в БД:
 * результат — существующая категория, предложение новой или «Прочие».
 * <ol>
 *   <li>Крошки просматриваются с конца: берём самую узкую категорию, которая у нас есть как лист.</li>
 *   <li>Если такого листа нет, но нашёлся предок без товаров — предлагаем новую категорию под ним.</li>
 *   <li>Если не совпало ничего, предлагаем новый корень с новым листом (категории 0 уровня создавать разрешено).</li>
 *   <li>Без крошек, при единственной незнакомой крошке или когда подходящий родитель занят товарами — «Прочие».</li>
 * </ol>
 * Существующие категории 0 уровня не меняются; товар кладётся только в лист.
 */
@Component
public class CategoryResolver {

    public CategoryResolution resolve(List<String> breadcrumbs, CategoryTree tree) {
        List<String> crumbs = breadcrumbs == null ? List.of() : breadcrumbs.stream()
                .filter(c -> c != null && !c.isBlank())
                .map(String::trim)
                .toList();
        if (crumbs.isEmpty()) {
            return CategoryResolution.other("Нет хлебных крошек");
        }
        List<String> keys = crumbs.stream().map(CategoryNames::key).toList();
        int last = crumbs.size() - 1;

        // 1. Существующий лист по самой узкой крошке.
        for (int i = last; i >= 0; i--) {
            Optional<CategoryNode> leaf = bestMatch(tree, keys, i, true);
            if (leaf.isPresent() && !tree.isRoot(leaf.get())) {
                return CategoryResolution.existing(leaf.get().id());
            }
        }

        // Узкая крошка совпала с категорией, у которой есть подкатегории (или с корнем): товар в неё не кладём
        // и дубля под тем же именем не плодим.
        Optional<CategoryNode> narrowest = bestMatch(tree, keys, last, false);
        if (narrowest.isPresent()) {
            return CategoryResolution.other("Категория «" + narrowest.get().name()
                    + "» не принимает товары напрямую (есть подкатегории или это категория верхнего уровня)");
        }

        // 2. Новый лист под самым глубоким совпавшим предком без товаров.
        for (int i = last - 1; i >= 0; i--) {
            Optional<CategoryNode> parent = bestMatch(tree, keys, i, false);
            if (parent.isPresent()) {
                CategoryNode node = parent.get();
                if (node.productCount() > 0) {
                    return CategoryResolution.other("Категория «" + node.name()
                            + "» уже содержит товары, подкатегорию в ней не создаём");
                }
                return CategoryResolution.propose(CategoryProposal.under(node.id(), crumbs.get(last)));
            }
        }

        // Единственная крошка, которую мы не знаем: корень товары не принимает.
        if (crumbs.size() == 1) {
            return CategoryResolution.other("Категория «" + crumbs.get(0) + "» не найдена");
        }

        // 3. Ничего не совпало: новый корень + новый лист.
        return CategoryResolution.propose(CategoryProposal.newBranch(crumbs.get(0), crumbs.get(last)));
    }

    /**
     * Лучший узел для крошки {@code index}. Из нескольких одноимённых побеждает тот, чьи предки
     * совпадают с более ранними крошками; при равенстве — с меньшим id (детерминированно).
     *
     * @param leavesOnly true — только листья (кандидаты для товара), false — любые узлы без товаров-ограничений
     */
    private Optional<CategoryNode> bestMatch(CategoryTree tree, List<String> keys, int index, boolean leavesOnly) {
        String key = keys.get(index);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        List<CategoryNode> candidates = new ArrayList<>();
        for (CategoryNode node : tree.all()) {
            if (!CategoryNames.key(node.name()).equals(key)) {
                continue;
            }
            if (!leavesOnly || tree.isLeaf(node)) {
                candidates.add(node);
            }
        }
        return candidates.stream().max(
                Comparator.comparingInt((CategoryNode n) -> ancestorOverlap(tree, n, keys, index))
                        .thenComparing(Comparator.comparingLong(CategoryNode::id).reversed()));
    }

    private int ancestorOverlap(CategoryTree tree, CategoryNode node, List<String> keys, int index) {
        int score = 0;
        for (CategoryNode ancestor : tree.ancestorsOf(node)) {
            String ancestorKey = CategoryNames.key(ancestor.name());
            for (int i = 0; i < index; i++) {
                if (keys.get(i).equals(ancestorKey)) {
                    score++;
                    break;
                }
            }
        }
        return score;
    }
}
