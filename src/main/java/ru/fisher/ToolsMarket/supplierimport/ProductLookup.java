package ru.fisher.ToolsMarket.supplierimport;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

/** Лёгкий поиск существующих товаров (без загрузки сущностей и их связей). */
@Component
@RequiredArgsConstructor
public class ProductLookup {

    public record Existing(long id, String sku, String name, BigDecimal price, String sourceUrl) {
    }

    private final JdbcTemplate jdbc;

    /** Артикул сравнивается без учёта регистра. */
    public Optional<Existing> bySku(String sku) {
        if (sku == null || sku.isBlank()) {
            return Optional.empty();
        }
        return first("WHERE upper(sku) = upper(?)", sku.trim());
    }

    public Optional<Existing> bySourceUrl(String url) {
        if (url == null || url.isBlank()) {
            return Optional.empty();
        }
        return first("WHERE source_url = ?", url);
    }

    public int imageCount(long productId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_image WHERE product_id = ?", Integer.class, productId);
        return count == null ? 0 : count;
    }

    private Optional<Existing> first(String where, Object arg) {
        return jdbc.query(
                "SELECT id, sku, name, price, source_url FROM product " + where + " ORDER BY id LIMIT 1",
                (rs, i) -> new Existing(rs.getLong("id"), rs.getString("sku"), rs.getString("name"),
                        rs.getBigDecimal("price"), rs.getString("source_url")),
                arg).stream().findFirst();
    }
}
