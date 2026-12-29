package ru.fisher.ToolsMarket.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import ru.fisher.ToolsMarket.PostgresTestConfig;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
class ProductAvailabilityAliasMigrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aliasTableExistsWithRequiredColumns() {
        Integer count = jdbc.queryForObject("""
                SELECT count(*)
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'product_availability_alias'
                  AND column_name IN ('product_id', 'alias_type', 'raw_value',
                                      'normalized_value', 'source', 'auto_matched',
                                      'created_at', 'last_seen_at')
                """, Integer.class);

        assertThat(count).isEqualTo(8);
    }

    @Test
    void aliasProductFkCascadesOnDelete() {
        String deleteRule = jdbc.queryForObject("""
                SELECT c.confdeltype
                FROM pg_constraint c
                JOIN pg_class t ON t.oid = c.conrelid
                JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = c.conkey[1]
                WHERE t.relname = 'product_availability_alias'
                  AND c.contype = 'f'
                  AND a.attname = 'product_id'
                """, String.class);

        assertThat(deleteRule).isEqualTo("c");
    }

    @Test
    void aliasValueUniqueAndLookupIndexesExist() {
        String uniqueIndex = jdbc.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname = 'uk_product_availability_alias_value'
                """, String.class);
        String lookupIndex = jdbc.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname = 'idx_product_availability_alias_lookup'
                """, String.class);

        assertThat(uniqueIndex)
                .containsIgnoringCase("UNIQUE")
                .contains("product_id")
                .contains("alias_type")
                .contains("normalized_value");
        assertThat(lookupIndex)
                .contains("alias_type")
                .contains("normalized_value");
    }
}
