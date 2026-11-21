package ru.fisher.ToolsMarket.supplierimport.category;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/** Загружает снимок дерева категорий одним запросом (около двухсот строк). */
@Component
@RequiredArgsConstructor
public class CategoryTreeLoader {

    private final JdbcTemplate jdbc;

    public CategoryTree load() {
        List<CategoryNode> nodes = jdbc.query("""
                SELECT c.id, c.name, c.parent_id,
                       (SELECT COUNT(*) FROM product_category pc WHERE pc.category_id = c.id) AS product_count
                FROM category c
                """, (rs, i) -> {
            // wasNull() относится к последней прочитанной колонке, поэтому проверяем сразу после parent_id.
            long parent = rs.getLong("parent_id");
            Long parentId = rs.wasNull() ? null : parent;
            return new CategoryNode(
                    rs.getLong("id"),
                    rs.getString("name"),
                    parentId,
                    rs.getInt("product_count"));
        });
        return new CategoryTree(nodes);
    }
}
