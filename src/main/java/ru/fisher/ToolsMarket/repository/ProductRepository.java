package ru.fisher.ToolsMarket.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import ru.fisher.ToolsMarket.models.Category;
import ru.fisher.ToolsMarket.models.Product;
import ru.fisher.ToolsMarket.models.ProductType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    Optional<Product> findByTitle(String title);

    Optional<Product> findBySku(String sku);

    /**
     * Поиск по префиксу title. Нужен, когда клиент обрезал URL на первом non-ASCII
     * байте и пришёл на /product/&lt;slug&gt;- без кириллического SKU. Подчёркивания в
     * LIKE — одиночный wildcard, поэтому точный префикс отбирается в Java.
     */
    @Query("SELECT p.title FROM Product p WHERE p.title LIKE :prefix || '%' AND p.active = true")
    List<String> findTitlesByPrefix(@Param("prefix") String prefix);

    @Query("SELECT p.title FROM Product p WHERE p.title IN :titles AND p.active = true")
    List<String> findTitlesByTitleIn(@Param("titles") Collection<String> titles);

    @Query("SELECT p.title as title, p.createdAt as createdAt, p.updatedAt as updatedAt " +
            "FROM Product p WHERE p.active = true")
    List<Object[]> findAllForSitemap();

    /**
     * Найти все продукты по списку SKU (для массовых операций)
     */
    @Query("SELECT p FROM Product p WHERE p.sku IN :skus")
    List<Product> findAllBySkus(@Param("skus") Set<String> skus);

    /**
     * Найти продукты по списку SKU с предварительной загрузкой всех связей,
     * которые нужны импортёрам (картинки, значения атрибутов + сами атрибуты
     * и их категории). Это устраняет N+1 запросы в YmlOfferImporter.
     */
    @Query("SELECT DISTINCT p FROM Product p " +
            "LEFT JOIN FETCH p.images " +
            "LEFT JOIN FETCH p.attributeValues av " +
            "LEFT JOIN FETCH av.attribute a " +
            "LEFT JOIN FETCH a.category " +
            "WHERE p.sku IN :skus")
    List<Product> findAllBySkusWithDetails(@Param("skus") Set<String> skus);

    @Query("SELECT new Product(p.sku, p.title, p.price) FROM Product p WHERE p.sku IN :skus")
    List<Product> findAllBySkusOptimized(@Param("skus") Set<String> skus);

    @Query("SELECT p.sku FROM Product p")
    Set<String> findAllSkus();

    @Query("SELECT p FROM Product p " +
            "JOIN p.categories c " +
            "WHERE c.id = :categoryId AND p.active = true")
    Page<Product> findActiveByCategory(@Param("categoryId") Long categoryId, Pageable pageable);

//    @Query("SELECT p FROM Product p " +
//            "WHERE (LOWER(p.name) LIKE LOWER(CONCAT('%', :q, '%')) " +
//            "OR LOWER(p.shortDescription) LIKE LOWER(CONCAT('%', :q, '%')) " +
//            "OR LOWER(p.description) LIKE LOWER(CONCAT('%', :q, '%')) " +
//            "OR LOWER(p.sku) LIKE LOWER(CONCAT('%', :q, '%'))) " +
//            "ORDER BY " +
//            "CASE WHEN LOWER(p.name) LIKE LOWER(CONCAT(:q, '%')) THEN 1 " +
//            "     WHEN LOWER(p.sku) = LOWER(:q) THEN 2 " +
//            "     ELSE 3 END, p.name")
//    Page<Product> searchProduct(@Param("q") String q, Pageable pageable);

    /**
     * Полнотекстовый поиск по каталогу. Запрос приходит бинд-параметром в виде
     * tsquery (см. SearchQueryBuilder.toTsQuery), поэтому GIN-индекс по
     * product.search_vector используется планировщиком всегда — в отличие от
     * LOWER(...) LIKE '%q%', который на generic plan сканирует таблицу.
     * Сортировку и пагинацию добавляет Spring Data по Pageable.
     */
    @Query(value = """
            SELECT p.* FROM product p
            WHERE p.search_vector @@ to_tsquery('simple'::regconfig, :tsquery)
              AND p.active = true
            """,
            countQuery = """
            SELECT count(*) FROM product p
            WHERE p.search_vector @@ to_tsquery('simple'::regconfig, :tsquery)
              AND p.active = true
            """,
            nativeQuery = true)
    Page<Product> searchProduct(@Param("tsquery") String tsquery, Pageable pageable);

    boolean existsByTitle(String title);

    boolean existsBySku(String sku);

    @Query("SELECT p FROM Product p LEFT JOIN FETCH p.images LEFT JOIN FETCH p.categories WHERE p.id = :id")
    Optional<Product> findByIdWithImagesAndCategories(@Param("id") Long id);

    boolean existsByCategoriesContaining(Category category);

    Page<Product> findByActiveTrue(Pageable pageable);

    /**
     * Id активных товаров нужных типов — по популярности.
     * Сначала берём только id (без JOIN FETCH по коллекциям), иначе Hibernate
     * применяет пагинацию в памяти при fetch-join коллекции.
     */
    @Query("SELECT p.id FROM Product p " +
            "WHERE p.active = true " +
            "AND p.availability = ru.fisher.ToolsMarket.models.ProductAvailability.IN_STOCK " +
            "AND p.productType IN :types " +
            "ORDER BY p.views DESC, p.updatedAt DESC")
    List<Long> findActiveIdsByProductTypes(@Param("types") Collection<ProductType> types, Pageable pageable);

    /**
     * Товары по id вместе с картинками — для карточек на главной.
     */
    @Query("SELECT DISTINCT p FROM Product p LEFT JOIN FETCH p.images WHERE p.id IN :ids")
    List<Product> findAllByIdsWithImages(@Param("ids") Collection<Long> ids);

    // Метод с явной загрузкой всех связей для редактирования
    @Query("SELECT DISTINCT p FROM Product p " +
            "LEFT JOIN FETCH p.categories c " +
            "LEFT JOIN FETCH p.images " +
            "LEFT JOIN FETCH c.attributes a " +
            "LEFT JOIN FETCH p.attributeValues av " +
            "LEFT JOIN FETCH av.attribute " +
            "WHERE p.id = :id")
    Optional<Product> findWithDetailsById(@Param("id") Long id);

    @Query("SELECT c.id FROM Product p JOIN p.categories c WHERE p.id = :productId")
    List<Long> findCategoryIdsByProductId(@Param("productId") Long productId);

    // Метод для страницы характеристик
    @EntityGraph(attributePaths = {"attributeValues", "attributeValues.attribute"})
    @Query("SELECT p FROM Product p WHERE p.id = :id")
    Optional<Product> findWithAttributesById(@Param("id") Long id);

    // Загружаем только одну коллекцию
    @EntityGraph(attributePaths = {"categories", "attributeValues", "attributeValues.attribute"})
    @Query("SELECT p FROM Product p " +
            "LEFT JOIN FETCH p.attributeValues av " +
            "LEFT JOIN FETCH av.attribute a " +
            "WHERE p.title = :title " +
            "ORDER BY a.sortOrder ASC NULLS LAST")
    Optional<Product> findByTitleWithAttributes(@Param("title") String title);

    @Query("SELECT DISTINCT p FROM Product p LEFT JOIN FETCH p.categories ORDER BY p.createdAt DESC")
    List<Product> findAllWithCategories();

    @Query("SELECT DISTINCT p FROM Product p " +
            "LEFT JOIN FETCH p.categories c " +
            "LEFT JOIN FETCH c.parent " + // если нужны родители категорий
            "LEFT JOIN FETCH p.images " +
            "LEFT JOIN FETCH p.attributeValues av " +
            "LEFT JOIN FETCH av.attribute a " +
            "LEFT JOIN FETCH a.category " + // категория атрибута
            "WHERE p.id = :id")
    Optional<Product> findByIdWithAllRelations(@Param("id") Long id);

}
