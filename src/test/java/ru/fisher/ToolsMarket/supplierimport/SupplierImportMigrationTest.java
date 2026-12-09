package ru.fisher.ToolsMarket.supplierimport;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.supplierimport.model.*;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V23: колонки источника в product, таблицы черновика импорта и правила FK.
 * Правила удаления проверяем по pg_constraint (как ProductDeletionFksMigrationTest):
 * сломанное правило удаления возвращается молча. JSONB-поля прогоняем через Hibernate
 * туда и обратно, потому что ddl-auto=validate в prod не ловит ошибки маппинга значений.
 */
@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
@Transactional
class SupplierImportMigrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @PersistenceContext
    private EntityManager em;

    @Test
    void productHasSourceColumns() {
        for (String column : List.of("source_url", "source_site", "source_checked_at")) {
            assertThat(columnExists("product", column)).as(column).isTrue();
        }
    }

    @Test
    void importItemHasSourceSkuColumns() {
        for (String column : List.of("source_sku", "source_sku_is_model", "source_name")) {
            assertThat(columnExists("import_item", column)).as(column).isTrue();
        }
    }

    @Test
    void importItemRowTextIndexIsPartial() {
        String def = jdbc.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = 'public' AND indexname = ?
                """, new Object[]{"idx_import_item_raw_text_applied"}, String.class);

        assertThat(def)
                .contains("(raw_text)")
                .contains("WHERE")
                .contains("applied_at IS NOT NULL")
                .contains("product_id IS NOT NULL");
    }

    @Test
    void importItemFollowsJobDeletion() {
        assertThat(deleteRule("import_item", "job_id")).isEqualTo("c");
    }

    @Test
    void importItemSurvivesProductAndCategoryDeletion() {
        assertThat(deleteRule("import_item", "product_id")).isEqualTo("n");
        assertThat(deleteRule("import_item", "category_id")).isEqualTo("n");
    }

    @Test
    void importJobSurvivesUserDeletion() {
        assertThat(deleteRule("import_job", "created_by_user_id")).isEqualTo("n");
    }

    @Test
    void importItemRoundTripsJsonColumns() {
        ImportJob job = new ImportJob();
        job.setFileName("AllProducts.xlsx");
        em.persist(job);

        ImportItem item = new ImportItem();
        item.setJobId(job.getId());
        item.setRowNum(5);
        item.setRawText("1010-02-FR0600 Молоток 600г. Sturm!");
        item.setSourceSku("1010-02-FR0600");
        item.setSourceName("Молоток 600г. Sturm!");
        item.setRoute(Route.STURM);
        item.setStatus(ImportItemStatus.FOUND);
        item.setDecision(ImportDecision.NEW_NEEDS_APPROVAL);
        item.setProposedPrice(new BigDecimal("640.00"));
        item.setBreadcrumbs(List.of("Ручной инструмент", "Молотки"));
        item.setCategoryProposal(CategoryProposal.under(7L, "Молотки").asAccepted());
        item.setSpecs(List.of(new SpecValue("Масса нетто", "кг", "0,8")));
        item.setImageUrls(List.of("https://sturmtools.ru/upload/a.jpg"));
        item.setPriceEvidence(List.of(
                new PriceOffer("sturmtools.ru", "https://sturmtools.ru/x/", new BigDecimal("640"))));
        em.persist(item);
        em.flush();
        em.clear();

        ImportItem loaded = em.find(ImportItem.class, item.getId());

        assertThat(loaded.getBreadcrumbs()).containsExactly("Ручной инструмент", "Молотки");
        assertThat(loaded.getCategoryProposal()).isEqualTo(CategoryProposal.under(7L, "Молотки").asAccepted());
        assertThat(loaded.getSpecs()).containsExactly(new SpecValue("Масса нетто", "кг", "0,8"));
        assertThat(loaded.getImageUrls()).containsExactly("https://sturmtools.ru/upload/a.jpg");
        assertThat(loaded.getPriceEvidence()).hasSize(1);
        assertThat(loaded.getPriceEvidence().get(0).site()).isEqualTo("sturmtools.ru");
        assertThat(loaded.getPriceEvidence().get(0).price()).isEqualByComparingTo("640");
        assertThat(loaded.getProposedPrice()).isEqualByComparingTo("640.00");
        assertThat(loaded.getDecision()).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(loaded.getSourceSku()).isEqualTo("1010-02-FR0600");
        assertThat(loaded.isSourceSkuIsModel()).isFalse();
        assertThat(loaded.getSourceName()).isEqualTo("Молоток 600г. Sturm!");
    }

    @Test
    void oldCategoryProposalJsonWithoutAcceptedReadsAsNotAccepted() {
        ImportJob job = new ImportJob();
        job.setFileName("old-json.xlsx");
        em.persist(job);

        ImportItem item = new ImportItem();
        item.setJobId(job.getId());
        item.setRowNum(1);
        item.setRawText("Старая строка");
        item.setStatus(ImportItemStatus.FOUND);
        em.persist(item);
        em.flush();
        jdbc.update("UPDATE import_item SET category_proposal = ?::jsonb WHERE id = ?",
                "{\"parentId\":7,\"name\":\"Молотки\"}", item.getId());
        em.clear();

        CategoryProposal loaded = em.find(ImportItem.class, item.getId()).getCategoryProposal();

        assertThat(loaded).isEqualTo(CategoryProposal.under(7L, "Молотки"));
        assertThat(loaded.accepted()).isFalse();
    }

    @Test
    void importItemNullJsonColumnsStayNull() {
        ImportJob job = new ImportJob();
        job.setFileName("empty.xlsx");
        em.persist(job);

        ImportItem item = new ImportItem();
        item.setJobId(job.getId());
        item.setRowNum(1);
        item.setRawText("Щетка угольная");
        item.setStatus(ImportItemStatus.SKIPPED);
        em.persist(item);
        em.flush();
        em.clear();

        ImportItem loaded = em.find(ImportItem.class, item.getId());

        assertThat(loaded.getSpecs()).isNull();
        assertThat(loaded.getCategoryProposal()).isNull();
        assertThat(loaded.getPriceEvidence()).isNull();
    }

    private boolean columnExists(String table, String column) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = ? AND column_name = ?)
                """, new Object[]{table, column}, Boolean.class));
    }

    /** confdeltype: a — NO ACTION, r — RESTRICT, c — CASCADE, n — SET NULL, d — SET DEFAULT */
    private String deleteRule(String table, String column) {
        return jdbc.queryForObject("""
                SELECT c.confdeltype
                FROM pg_constraint c
                JOIN pg_class t ON t.oid = c.conrelid
                JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = c.conkey[1]
                WHERE t.relname = ?
                  AND c.contype = 'f'
                  AND a.attname = ?
                """, new Object[]{table, column}, String.class);
    }
}
