package ru.fisher.ToolsMarket.supplierimport.category;

import java.util.*;

/** Снимок дерева категорий: нужен, чтобы подбирать категорию без запросов к БД. */
public class CategoryTree {

    private final Map<Long, CategoryNode> nodes = new LinkedHashMap<>();
    private final Map<Long, List<CategoryNode>> children = new HashMap<>();

    public CategoryTree(Collection<CategoryNode> all) {
        all.stream().sorted(Comparator.comparingLong(CategoryNode::id)).forEach(n -> nodes.put(n.id(), n));
        for (CategoryNode node : nodes.values()) {
            if (node.parentId() != null) {
                children.computeIfAbsent(node.parentId(), id -> new ArrayList<>()).add(node);
            }
        }
    }

    public Collection<CategoryNode> all() {
        return nodes.values();
    }

    public Optional<CategoryNode> find(long id) {
        return Optional.ofNullable(nodes.get(id));
    }

    public boolean isRoot(CategoryNode node) {
        return node.parentId() == null;
    }

    public boolean hasChildren(CategoryNode node) {
        return children.containsKey(node.id());
    }

    /** Категория, в которую можно класть товар: нет подкатегорий. */
    public boolean isLeaf(CategoryNode node) {
        return !hasChildren(node);
    }

    public List<CategoryNode> childrenOf(CategoryNode node) {
        return children.getOrDefault(node.id(), List.of());
    }

    /** Предки от ближайшего к корню, сам узел не входит. */
    public List<CategoryNode> ancestorsOf(CategoryNode node) {
        List<CategoryNode> result = new ArrayList<>();
        Long parentId = node.parentId();
        while (parentId != null) {
            CategoryNode parent = nodes.get(parentId);
            if (parent == null) {
                break;
            }
            result.add(parent);
            parentId = parent.parentId();
        }
        return result;
    }

    public CategoryNode rootOf(CategoryNode node) {
        List<CategoryNode> ancestors = ancestorsOf(node);
        return ancestors.isEmpty() ? node : ancestors.get(ancestors.size() - 1);
    }
}
