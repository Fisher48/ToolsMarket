package ru.fisher.ToolsMarket.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ru.fisher.ToolsMarket.dto.ProductDTO.ProductCardDto;
import ru.fisher.ToolsMarket.models.ProductAvailability;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class CategoryJdbcRepository {

    private final JdbcTemplate jdbcTemplate;


    public Page<ProductCardDto> findProductsByCategory(
            Long categoryId,
            Long userId,
            String sort,
            int page,
            int size) {

        // 1. Считаем общее количество и ограничиваем страницу последней.
        // Без этого page * size переполняет int на больших значениях из query.
        long total = countProductsByCategory(categoryId);
        long totalPages = size > 0 ? (total + size - 1) / size : 0;
        int safePage = totalPages == 0
                ? 0
                : (int) Math.min(Math.max((long) page, 0), totalPages - 1);

        // 2. Получаем товары с пагинацией
        List<ProductCardDto> products = findProducts(categoryId, userId, sort, safePage, size);

        return new PageImpl<>(products, PageRequest.of(safePage, size), total);
    }

    /**
     * Только товары в категории — без категории!
     */
    public List<ProductCardDto> findProducts(
            Long categoryId,
            Long userId,
            String sort,
            int page,
            int size) {

        // Наличие всегда первично: сначала «В наличии», затем «Под заказ»,
        // затем «Нет в наличии». Выбранная пользователем сортировка применяется
        // внутри каждой группы наличия.
        String availabilityOrder = "CASE p.availability " +
                "WHEN 'IN_STOCK' THEN 0 WHEN 'ON_ORDER' THEN 1 ELSE 2 END ASC";

        String secondaryOrder = switch (sort) {
            case "price_asc" -> "p.price ASC";
            case "price_desc" -> "p.price DESC";
            case "popularity" -> "p.views DESC";
            default -> "p.name ASC";
        };

        String orderBy = availabilityOrder + ", " + secondaryOrder;

        String productsSql = String.format("""
    SELECT 
        p.id,
        p.title,
        p.short_description,
        p.active,
        p.availability,
        p.name,
        p.sku,
        p.price,
        (SELECT pi.url FROM product_image pi 
         WHERE pi.product_id = p.id 
         ORDER BY pi.sort_order LIMIT 1) as main_image_url,
        ud.discount_percentage,
        ROUND(p.price * (1 - COALESCE(ud.discount_percentage, 0) / 100), 2) as discounted_price,
        CASE WHEN ud.discount_percentage IS NOT NULL AND ud.is_active = true
             THEN true ELSE false END as has_discount,
        CASE WHEN ci.id IS NOT NULL THEN true ELSE false END as in_cart,
        COALESCE(ci.quantity, 0) as cart_quantity
    FROM product p
    JOIN product_category pc ON pc.product_id = p.id
    LEFT JOIN user_discounts ud ON ud.user_type = ?
        AND ud.product_type = p.product_type
        AND ud.is_active = true
        AND p.availability = 'IN_STOCK'
    LEFT JOIN cart_item ci ON ci.product_id = p.id
        AND ci.cart_id = (SELECT id FROM cart WHERE user_id = ?)
    WHERE pc.category_id = ? AND p.active = true
    ORDER BY %s
    LIMIT ? OFFSET ?
    """, orderBy);

        String userType = userId != null ? getUserType(userId) : "REGULAR";
        long offset = (long) page * size;

        return jdbcTemplate.query(
                productsSql,
                new Object[]{userType, userId, categoryId, size, offset},
                (rs, rowNum) -> ProductCardDto.builder()
                        .id(rs.getLong("id"))
                        .title(rs.getString("title"))
                        .name(rs.getString("name"))
                        .sku(rs.getString("sku"))
                        .active(rs.getBoolean("active"))
                        .availability(ProductAvailability.valueOf(rs.getString("availability")))
                        .shortDescription(rs.getString("short_description"))
                        .price(rs.getBigDecimal("price"))
                        .mainImageUrl(rs.getString("main_image_url"))  // ← добавить
                        .discountPercentage(rs.getBigDecimal("discount_percentage"))
                        .discountedPrice(rs.getBigDecimal("discounted_price"))
                        .hasDiscount(rs.getBoolean("has_discount"))
                        .inCart(rs.getBoolean("in_cart"))
                        .cartQuantity(rs.getInt("cart_quantity"))
                        .build()
        );
    }

    public long countProductsByCategory(Long categoryId) {
        String sql = """
            SELECT COUNT(*)
            FROM product p
            JOIN product_category pc ON pc.product_id = p.id
            WHERE pc.category_id = ? AND p.active = true
            """;
        return jdbcTemplate.queryForObject(sql, new Object[]{categoryId}, Long.class);
    }

    private String getUserType(Long userId) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT user_type FROM users WHERE id = ?",
                    new Object[]{userId},
                    String.class
            );
        } catch (Exception e) {
            return "REGULAR";
        }
    }
}
